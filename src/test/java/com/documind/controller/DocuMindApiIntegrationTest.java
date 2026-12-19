package com.documind.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * End-to-end API tests through MockMvc with the real agents, retriever and storage, and a mocked {@link ChatModel}
 * that answers each agent according to its system prompt. No network and no real LLM are involved.
 */
@SpringBootTest(properties = { "LLM_PROVIDER=none", "LLM_API_KEY=", "AGENT_MAX_ATTEMPTS=3" })
@ActiveProfiles("test")
@AutoConfigureMockMvc
class DocuMindApiIntegrationTest {

	private static final Path SAMPLES = Path.of("samples");

	/** Matches the evidence header lines rendered by EvidencePromptFormatter. */
	private static final Pattern EVIDENCE_LINE = Pattern
		.compile("^\\[(E\\d+)] document: \"([^\"]+)\" \\| [^|]+ \\| retrieved for: ([^|]+) \\|", Pattern.MULTILINE);

	@Autowired
	private MockMvc mvc;

	@MockitoBean
	private ChatModel chatModel;

	@Test
	void successfulInvestigationProducesVerifiedCitedReport() throws Exception {
		String doc1 = upload("migration/architecture-review-notes.txt");
		String doc2 = upload("migration/microservices-migration-assessment.txt");
		answerWith(llm(planner("""
				{"intent": "Assess migration risks", "objectives": ["Identify risks"],
				 "subQuestions": [
				  {"question": "What are the technical risks of the microservices migration?",
				   "expectedInformation": "Technical risks", "keywords": ["data consistency", "latency", "sagas"]},
				  {"question": "What are the financial risks and costs of the migration?",
				   "expectedInformation": "Costs", "keywords": ["infrastructure cost", "training budget", "contingency"]}
				 ]}"""), DocuMindApiIntegrationTest::findingPerEvidence, DocuMindApiIntegrationTest::citeAll));

		MvcResult result = investigate("""
				{"question": "What are the main technical and financial risks of the microservices migration?",
				 "documentIds": ["%s", "%s"]}""".formatted(doc1, doc2))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.investigationId", startsWith("inv-")))
			.andExpect(jsonPath("$.status").value("COMPLETED"))
			.andExpect(jsonPath("$.traceUrl", containsString("/trace")))
			.andExpect(jsonPath("$.report.investigationQuestions", hasSize(2)))
			.andExpect(jsonPath("$.report.keyFindings").isNotEmpty())
			.andExpect(jsonPath("$.report.sources").isNotEmpty())
			.andExpect(jsonPath("$.report.sources[*].verified", everyItem(org.hamcrest.Matchers.is(true))))
			.andExpect(jsonPath("$.report.executiveSummary", not(containsString("E99"))))
			.andExpect(jsonPath("$.report.markdown", containsString("[E1]")))
			.andReturn();

		List<String> sourceDocs = JsonPath.read(body(result), "$.report.sources[*].documentId");
		assertThat(sourceDocs).isNotEmpty().allMatch(id -> id.equals(doc1) || id.equals(doc2));
		assertThat(JsonPath.<String>read(body(result), "$.evidenceAssessment")).isNotEqualTo("INSUFFICIENT");
		verify(chatModel, times(3)).call(any(Prompt.class));

		String investigationId = JsonPath.read(body(result), "$.investigationId");
		mvc.perform(get("/api/investigations/{id}", investigationId))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("COMPLETED"));
		mvc.perform(get("/api/investigations"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$[*].investigationId", hasItem(investigationId)));
		mvc.perform(get("/api/investigations/{id}/trace", investigationId))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("COMPLETED"))
			.andExpect(jsonPath("$.agents", hasSize(4)))
			.andExpect(jsonPath("$.agents[*].agent").value(org.hamcrest.Matchers.contains("INVESTIGATION_PLANNER",
					"EVIDENCE_RESEARCHER", "EVIDENCE_ANALYST", "REPORT_GENERATOR")))
			.andExpect(jsonPath("$.agents[*].status", everyItem(org.hamcrest.Matchers.is("SUCCESS"))))
			.andExpect(jsonPath("$.agents[*].attempts", everyItem(org.hamcrest.Matchers.is(1))));
	}

	@Test
	void conflictingDocumentsAreReportedAsConflict() throws Exception {
		String statusReport = upload("conflict/project-status-report.txt");
		String audit = upload("conflict/independent-audit-report.pdf");
		answerWith(llm(planner("""
				{"intent": "Verify migration delivery", "objectives": ["Check schedule and budget"],
				 "subQuestions": [
				  {"question": "How long did the customer accounts migration take and did it stay within budget?",
				   "expectedInformation": "Duration and cost",
				   "keywords": ["customer accounts migration", "months", "budget", "million USD"]}
				 ]}"""), DocuMindApiIntegrationTest::conflictBetweenDocuments, DocuMindApiIntegrationTest::citeAll));

		MvcResult result = investigate("""
				{"question": "Was the customer accounts migration delivered on time and within budget?",
				 "maxSubQuestions": 3, "documentIds": ["%s", "%s"]}""".formatted(statusReport, audit))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("COMPLETED"))
			.andExpect(jsonPath("$.report.conflicts", hasSize(1)))
			.andExpect(jsonPath("$.report.conflicts[0].sideA.evidenceIds").isNotEmpty())
			.andExpect(jsonPath("$.report.conflicts[0].sideB.evidenceIds").isNotEmpty())
			.andExpect(jsonPath("$.report.investigationQuestions[0].status").value("CONFLICTING_EVIDENCE"))
			.andReturn();

		List<String> documentNames = JsonPath.read(body(result), "$.report.sources[*].documentName");
		assertThat(documentNames).contains("project-status-report.txt", "independent-audit-report.pdf");
		List<Integer> pdfPages = JsonPath.read(body(result),
				"$.report.sources[?(@.documentName == 'independent-audit-report.pdf')].pageNumber");
		assertThat(pdfPages).isNotEmpty().allMatch(page -> page != null && page >= 1);
	}

	@Test
	void unrelatedQuestionIsInsufficientAndSkipsAnalystAndReportLlmCalls() throws Exception {
		String memo = upload("unrelated/office-relocation-memo.txt");
		answerWith(llm(planner("""
				{"intent": "Revenue analysis", "objectives": ["Find revenue"],
				 "subQuestions": [
				  {"question": "What was the semiconductor division revenue in fiscal 2023?",
				   "expectedInformation": "Revenue figure", "keywords": ["semiconductor", "revenue", "fiscal"]}
				 ]}"""), prompt -> fail("analyst must not be called"), prompt -> fail("report must not be called")));

		investigate("""
				{"question": "What was the semiconductor division revenue in fiscal 2023?", "documentIds": ["%s"]}"""
			.formatted(memo))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("COMPLETED"))
			.andExpect(jsonPath("$.evidenceAssessment").value("INSUFFICIENT"))
			.andExpect(jsonPath("$.report.sources").isEmpty())
			.andExpect(jsonPath("$.report.keyFindings").isEmpty())
			.andExpect(jsonPath("$.report.investigationQuestions[0].status").value("UNANSWERED"))
			.andExpect(jsonPath("$.report.executiveSummary", containsString("insufficient")));

		verify(chatModel, times(1)).call(any(Prompt.class));
	}

	@Test
	void reportWithoutValidCitationsFailsAfterRetriesWithTraceOfAttempts() throws Exception {
		String doc = upload("migration/microservices-migration-assessment.txt");
		answerWith(llm(planner("""
				{"intent": "Costs", "objectives": ["Costs"],
				 "subQuestions": [{"question": "What does the migration cost?", "expectedInformation": "Costs",
				   "keywords": ["infrastructure cost", "training budget"]}]}"""),
				DocuMindApiIntegrationTest::findingPerEvidence, prompt -> """
						{"executiveSummary": "Costs rise sharply [E99].", "investigationScope": "Costs",
						 "detailedAnalysis": "Nothing cited validly [E42].", "conclusion": "Costly."}"""));

		MvcResult failure = investigate("""
				{"question": "What does the microservices migration cost?", "documentIds": ["%s"]}""".formatted(doc))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.code").value("AGENT_OUTPUT_INVALID"))
			.andExpect(jsonPath("$.failedAgent").value("Report Generator"))
			.andExpect(jsonPath("$.investigationId", startsWith("inv-")))
			.andExpect(jsonPath("$.details[0]", containsString("/trace")))
			.andReturn();

		String investigationId = JsonPath.read(body(failure), "$.investigationId");
		mvc.perform(get("/api/investigations/{id}/trace", investigationId))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("FAILED"))
			.andExpect(jsonPath("$.failure.failedAgent").value("Report Generator"))
			.andExpect(jsonPath("$.agents[0].status").value("SUCCESS"))
			.andExpect(jsonPath("$.agents[1].status").value("SUCCESS"))
			.andExpect(jsonPath("$.agents[2].status").value("SUCCESS"))
			.andExpect(jsonPath("$.agents[3].agent").value("REPORT_GENERATOR"))
			.andExpect(jsonPath("$.agents[3].status").value("FAILED"))
			.andExpect(jsonPath("$.agents[3].attempts").value(3))
			.andExpect(jsonPath("$.agents[3].retryCount").value(2))
			.andExpect(jsonPath("$.agents[3].failedAttempts", hasSize(3)))
			.andExpect(jsonPath("$.agents[3].errorCode").value("AGENT_OUTPUT_INVALID"));

		// planner + analyst + three report attempts
		verify(chatModel, times(5)).call(any(Prompt.class));
	}

	@Test
	void invalidPlannerOutputFailsAndSkipsDownstreamAgents() throws Exception {
		String doc = upload("migration/architecture-review-notes.txt");
		answerWith(llm(prompt -> "I'm sorry, I cannot produce JSON today.", prompt -> fail("analyst"),
				prompt -> fail("report")));

		MvcResult failure = investigate("""
				{"question": "What are the risks?", "documentIds": ["%s"]}""".formatted(doc))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.code").value("INVALID_LLM_OUTPUT"))
			.andExpect(jsonPath("$.failedAgent").value("Investigation Planner"))
			.andReturn();

		mvc.perform(get("/api/investigations/{id}/trace", JsonPath.<String>read(body(failure), "$.investigationId")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.agents[0].status").value("FAILED"))
			.andExpect(jsonPath("$.agents[0].attempts").value(3))
			.andExpect(jsonPath("$.agents[1].status").value("SKIPPED"))
			.andExpect(jsonPath("$.agents[2].status").value("SKIPPED"))
			.andExpect(jsonPath("$.agents[3].status").value("SKIPPED"));
	}

	@Test
	void documentLifecycleUploadListGetDelete() throws Exception {
		MvcResult uploaded = mvc
			.perform(multipart("/api/documents/upload").file(sample("conflict/independent-audit-report.pdf")))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.documentId", startsWith("doc-")))
			.andExpect(jsonPath("$.filename").value("independent-audit-report.pdf"))
			.andExpect(jsonPath("$.status").value("INDEXED"))
			.andExpect(jsonPath("$.pageNumbersAvailable").value(true))
			.andExpect(jsonPath("$.chunkCount").isNumber())
			.andReturn();
		String id = JsonPath.read(body(uploaded), "$.documentId");

		mvc.perform(get("/api/documents"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$[*].documentId", hasItem(id)));
		mvc.perform(get("/api/documents/{id}", id))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.metadata.documentId").value(id))
			.andExpect(jsonPath("$.metadata.pageCount").value(2))
			.andExpect(jsonPath("$.contentPreview", containsString("Independent Audit Report")));
		mvc.perform(delete("/api/documents/{id}", id)).andExpect(status().isNoContent());
		mvc.perform(get("/api/documents/{id}", id))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("DOCUMENT_NOT_FOUND"));
	}

	@Test
	void uploadRejectsEmptyAndUnsupportedFiles() throws Exception {
		mvc.perform(multipart("/api/documents/upload")
			.file(new MockMultipartFile("file", "empty.txt", "text/plain", new byte[0])))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_DOCUMENT"));
		mvc.perform(multipart("/api/documents/upload").file(new MockMultipartFile("file", "setup.exe",
				"application/octet-stream", new byte[] { 'M', 'Z', (byte) 0x90, 0, 3, 0, 0, 0 })))
			.andExpect(status().isUnsupportedMediaType())
			.andExpect(jsonPath("$.code").value("UNSUPPORTED_DOCUMENT_FORMAT"));
		byte[] png = { (byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n', 0, 0, 0, 13, 'I', 'H', 'D', 'R' };
		mvc.perform(multipart("/api/documents/upload")
			.file(new MockMultipartFile("file", "disguised.txt", "text/plain", png)))
			.andExpect(status().isUnsupportedMediaType())
			.andExpect(jsonPath("$.code").value("UNSUPPORTED_DOCUMENT_FORMAT"));
	}

	@Test
	void unknownResourcesReturn404() throws Exception {
		mvc.perform(get("/api/documents/doc-000000000000"))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("DOCUMENT_NOT_FOUND"));
		mvc.perform(delete("/api/documents/doc-000000000000")).andExpect(status().isNotFound());
		mvc.perform(get("/api/investigations/inv-000000000000"))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("INVESTIGATION_NOT_FOUND"));
		mvc.perform(get("/api/investigations/inv-000000000000/trace"))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("INVESTIGATION_NOT_FOUND"));

		upload("migration/architecture-review-notes.txt");
		investigate("""
				{"question": "What are the risks?", "documentIds": ["doc-000000000000"]}""")
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("DOCUMENT_NOT_FOUND"));
		verify(chatModel, times(0)).call(any(Prompt.class));
	}

	@Test
	void invalidInvestigationRequestsReturn400() throws Exception {
		investigate("""
				{"question": "   "}""")
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
			.andExpect(jsonPath("$.details", hasItem(containsString("question"))));
		investigate("""
				{"question": "Valid?", "topK": 0}""")
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
		investigate("{not json")
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
	}

	@Test
	void correlationIdIsEchoedOrGenerated() throws Exception {
		mvc.perform(get("/api/investigations/inv-000000000000").header("X-Correlation-Id", "test-corr-42"))
			.andExpect(status().isNotFound())
			.andExpect(header().string("X-Correlation-Id", "test-corr-42"))
			.andExpect(jsonPath("$.correlationId").value("test-corr-42"));
		mvc.perform(get("/api/documents").header("X-Correlation-Id", "bad value with spaces!"))
			.andExpect(status().isOk())
			.andExpect(header().string("X-Correlation-Id", not("bad value with spaces!")))
			.andExpect(header().exists("X-Correlation-Id"));
	}

	// ---------------------------------------------------------------- helpers

	private String upload(String sample) throws Exception {
		MvcResult result = mvc.perform(multipart("/api/documents/upload").file(sample(sample)))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.status").value("INDEXED"))
			.andReturn();
		return JsonPath.read(body(result), "$.documentId");
	}

	private static MockMultipartFile sample(String relative) throws IOException {
		Path path = SAMPLES.resolve(relative);
		String type = relative.endsWith(".pdf") ? MediaType.APPLICATION_PDF_VALUE : MediaType.TEXT_PLAIN_VALUE;
		return new MockMultipartFile("file", path.getFileName().toString(), type, Files.readAllBytes(path));
	}

	private org.springframework.test.web.servlet.ResultActions investigate(String json) throws Exception {
		return mvc.perform(post("/api/investigations").contentType(MediaType.APPLICATION_JSON).content(json));
	}

	private static String body(MvcResult result) throws IOException {
		return result.getResponse().getContentAsString();
	}

	private void answerWith(Function<Prompt, String> responder) {
		when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
			String json = responder.apply(invocation.getArgument(0));
			return new ChatResponse(List.of(new Generation(new AssistantMessage(json))));
		});
	}

	/** Routes each LLM call to the right canned/dynamic answer based on the agent's system prompt. */
	private static Function<Prompt, String> llm(Function<Prompt, String> planner, Function<Prompt, String> analyst,
			Function<Prompt, String> report) {
		return prompt -> {
			String system = text(prompt, MessageType.SYSTEM);
			if (system.contains("Investigation Planner agent")) {
				return planner.apply(prompt);
			}
			if (system.contains("Evidence Analyst agent")) {
				return analyst.apply(prompt);
			}
			if (system.contains("Report Generator agent")) {
				return report.apply(prompt);
			}
			throw new AssertionError("Unexpected prompt: " + system);
		};
	}

	private static Function<Prompt, String> planner(String json) {
		return prompt -> json;
	}

	private static String fail(String what) {
		throw new AssertionError("Unexpected LLM call: " + what);
	}

	private static String text(Prompt prompt, MessageType type) {
		return prompt.getInstructions()
			.stream()
			.filter(m -> m.getMessageType() == type)
			.map(Message::getText)
			.collect(Collectors.joining("\n"));
	}

	private record PromptEvidence(String id, String documentName, String subQuestionId) {
	}

	private static List<PromptEvidence> evidence(Prompt prompt) {
		List<PromptEvidence> items = new ArrayList<>();
		Matcher m = EVIDENCE_LINE.matcher(text(prompt, MessageType.USER));
		while (m.find()) {
			items.add(new PromptEvidence(m.group(1), m.group(2), m.group(3).split(",")[0].strip()));
		}
		assertThat(items).as("evidence in prompt").isNotEmpty();
		return items;
	}

	private static String findingPerEvidence(Prompt prompt) {
		AtomicInteger n = new AtomicInteger();
		String findings = evidence(prompt).stream()
			.map(e -> """
					{"subQuestionId": "%s", "statement": "Finding %d from %s", "type": "FACT", "confidence": "HIGH",
					 "evidenceIds": ["%s"]}""".formatted(e.subQuestionId(), n.incrementAndGet(), e.documentName(),
					e.id()))
			.collect(Collectors.joining(","));
		return """
				{"findings": [%s], "conflicts": [], "evidenceGaps": [], "unansweredQuestions": [],
				 "overallEvidenceAssessment": "SUFFICIENT", "assessmentRationale": "All sub-questions covered."}"""
			.formatted(findings);
	}

	private static String conflictBetweenDocuments(Prompt prompt) {
		Map<String, List<PromptEvidence>> byDoc = new LinkedHashMap<>();
		evidence(prompt).forEach(e -> byDoc.computeIfAbsent(e.documentName(), k -> new ArrayList<>()).add(e));
		List<PromptEvidence> status = byDoc.get("project-status-report.txt");
		List<PromptEvidence> audit = byDoc.get("independent-audit-report.pdf");
		assertThat(status).as("status report evidence").isNotNull();
		assertThat(audit).as("audit evidence").isNotNull();
		return """
				{"findings": [], "conflicts": [{"subQuestionId": "%s",
				  "description": "The status report and the audit disagree on duration and cost.",
				  "sideA": {"statement": "Completed in six months within budget.", "evidenceIds": ["%s"]},
				  "sideB": {"statement": "Took twelve months and cost 1.9 million USD.", "evidenceIds": ["%s"]},
				  "uncertaintyNote": "Sources disagree."}],
				 "evidenceGaps": [], "unansweredQuestions": [],
				 "overallEvidenceAssessment": "PARTIALLY_SUFFICIENT", "assessmentRationale": "Conflicting sources."}"""
			.formatted(status.get(0).subQuestionId(), status.get(0).id(), audit.get(0).id());
	}

	/** Cites every evidence ID from the prompt in the unsafe "[E1, E2]" format plus an unknown [E99]. */
	private static String citeAll(Prompt prompt) {
		String ids = evidence(prompt).stream().map(PromptEvidence::id).distinct().collect(Collectors.joining(", "));
		return """
				{"executiveSummary": "The documents answer the question [%s] [E99].",
				 "investigationScope": "Uploaded documents.",
				 "detailedAnalysis": "Details are in the sources [%s].",
				 "conclusion": "See the cited evidence [%s]."}""".formatted(ids, ids, ids);
	}

}
