package com.documind.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.documind.agent.output.AnalystLlmOutput;
import com.documind.agent.output.ReportLlmOutput;
import com.documind.exception.ErrorCode;
import com.documind.exception.LlmResponseFormatException;
import com.documind.model.evidence.EvidenceAssessment;
import com.documind.model.evidence.FindingType;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class StructuredOutputParserTest {

	private static final ValidatorFactory VALIDATORS = Validation.buildDefaultValidatorFactory();

	private static final String REPORT_JSON = """
			{"executiveSummary": "Summary [E1]", "investigationScope": "Scope", "detailedAnalysis": "Detail",
			 "conclusion": "Conclusion"}""";

	private final StructuredOutputParser parser = new StructuredOutputParser(VALIDATORS.getValidator());

	@AfterAll
	static void closeValidators() {
		VALIDATORS.close();
	}

	@Test
	void parsesJsonWrappedInMarkdownCodeFence() {
		ReportLlmOutput output = parser.parse("report", "```json\n" + REPORT_JSON + "\n```", ReportLlmOutput.class);

		assertThat(output.executiveSummary()).isEqualTo("Summary [E1]");
		assertThat(output.conclusion()).isEqualTo("Conclusion");
	}

	@Test
	void parsesJsonSurroundedByProse() {
		ReportLlmOutput output = parser.parse("report",
				"Sure! Here is the report:\n" + REPORT_JSON + "\nLet me know if you need more.", ReportLlmOutput.class);

		assertThat(output.detailedAnalysis()).isEqualTo("Detail");
	}

	@Test
	void ignoresUnknownFieldsAndAcceptsCaseInsensitiveEnumsAndSingleValues() {
		AnalystLlmOutput output = parser.parse("analysis", """
				{"findings": [{"subQuestionId": "SQ1", "statement": "Costs rise", "type": "fact",
				  "confidence": "very-high", "evidenceIds": "E1", "extra": true}],
				 "overallEvidenceAssessment": "partially_sufficient", "unexpected": 1}""", AnalystLlmOutput.class);

		assertThat(output.overallEvidenceAssessment()).isEqualTo(EvidenceAssessment.PARTIALLY_SUFFICIENT);
		assertThat(output.findings()).singleElement().satisfies(f -> {
			assertThat(f.type()).isEqualTo(FindingType.FACT);
			assertThat(f.confidence()).isNull();
			assertThat(f.evidenceIds()).containsExactly("E1");
		});
		assertThat(output.conflicts()).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = { "{\"executiveSummary\": \"unterminated", "{not json at all}", "I cannot help with that.",
			"   ", "null" })
	void invalidResponsesAreRetryableFormatErrors(String raw) {
		assertThatThrownBy(() -> parser.parse("report", raw, ReportLlmOutput.class))
			.isInstanceOfSatisfying(LlmResponseFormatException.class, ex -> {
				assertThat(ex.retryable()).isTrue();
				assertThat(ex.errorCode()).isEqualTo(ErrorCode.INVALID_LLM_OUTPUT);
			});
	}

	@Test
	void schemaViolationsAreReportedWithFieldDetails() {
		assertThatThrownBy(() -> parser.parse("report", "{\"executiveSummary\": \" \", \"detailedAnalysis\": \"x\"}",
				ReportLlmOutput.class))
			.isInstanceOfSatisfying(LlmResponseFormatException.class, ex -> {
				assertThat(ex.getMessage()).contains("violates the ReportLlmOutput schema");
				assertThat(ex.details()).anyMatch(d -> d.startsWith("conclusion:"))
					.anyMatch(d -> d.startsWith("executiveSummary:"));
			});
	}

}
