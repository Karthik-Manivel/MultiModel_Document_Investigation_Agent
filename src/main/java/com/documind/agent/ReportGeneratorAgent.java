package com.documind.agent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import com.documind.agent.output.ReportLlmOutput;
import com.documind.config.LlmProperties;
import com.documind.exception.AgentOutputValidationException;
import com.documind.llm.LlmClient;
import com.documind.llm.LlmRequest;
import com.documind.llm.LlmResponse;
import com.documind.llm.PromptTemplateFactory;
import com.documind.model.agent.AgentName;
import com.documind.model.agent.AgentResult;
import com.documind.model.agent.TokenUsage;
import com.documind.model.evidence.ConflictSide;
import com.documind.model.evidence.EvidenceAnalysis;
import com.documind.model.evidence.EvidenceAssessment;
import com.documind.model.evidence.EvidenceConflict;
import com.documind.model.evidence.EvidenceGap;
import com.documind.model.evidence.ResearchResult;
import com.documind.model.evidence.SupportedFinding;
import com.documind.model.evidence.UnansweredQuestion;
import com.documind.model.investigation.InvestigationPlan;
import com.documind.model.investigation.SubQuestion;
import com.documind.model.report.AnswerStatus;
import com.documind.model.report.InvestigationReport;
import com.documind.model.report.KeyFinding;
import com.documind.model.report.ReportQuestion;
import com.documind.model.report.SourceCitation;
import com.documind.report.ReportMarkdownRenderer;
import com.documind.util.TextUtils;
import com.documind.validation.CitationValidator;

import org.springframework.stereotype.Component;

/**
 * Agent 4 - turns the validated analysis into the final report. The LLM writes only the narrative; questions,
 * findings, conflicts, gaps and sources are assembled deterministically from validated data, and every citation is
 * verified against the stored document chunks before the report is returned.
 */
@Component
public class ReportGeneratorAgent implements Agent<ReportInput, InvestigationReport> {

	static final String INSUFFICIENT_STATEMENT = "The available evidence is insufficient to fully answer the investigation question.";

	private final LlmClient llmClient;

	private final PromptTemplateFactory prompts;

	private final CitationValidator citationValidator;

	private final ReportMarkdownRenderer renderer;

	private final LlmProperties llmProperties;

	public ReportGeneratorAgent(LlmClient llmClient, PromptTemplateFactory prompts,
			CitationValidator citationValidator, ReportMarkdownRenderer renderer, LlmProperties llmProperties) {
		this.llmClient = llmClient;
		this.prompts = prompts;
		this.citationValidator = citationValidator;
		this.renderer = renderer;
		this.llmProperties = llmProperties;
	}

	private record Narrative(String executiveSummary, String investigationScope, String detailedAnalysis,
			String conclusion, Set<String> citedIds, TokenUsage usage) {
	}

	@Override
	public AgentName name() {
		return AgentName.REPORT_GENERATOR;
	}

	@Override
	public AgentResult<InvestigationReport> execute(ReportInput input) {
		InvestigationPlan plan = input.plan();
		EvidenceAnalysis analysis = input.analysis();
		ResearchResult research = analysis.research();
		List<String> warnings = new ArrayList<>();

		Map<String, SourceCitation> citations = citationValidator.buildCitations(research.evidence());
		Set<String> verified = citations.values()
			.stream()
			.filter(SourceCitation::verified)
			.map(SourceCitation::evidenceId)
			.collect(Collectors.toCollection(LinkedHashSet::new));
		List<String> unverified = citations.keySet().stream().filter(id -> !verified.contains(id)).toList();
		if (!unverified.isEmpty()) {
			warnings.add("Evidence " + unverified + " could not be verified against the stored documents and is "
					+ "excluded from citations");
		}

		List<KeyFinding> keyFindings = new ArrayList<>();
		for (SupportedFinding finding : analysis.supportedFindings()) {
			List<String> ids = finding.evidenceIds().stream().filter(verified::contains).toList();
			if (ids.isEmpty()) {
				warnings.add("Finding " + finding.findingId() + " removed: none of its citations could be verified");
				continue;
			}
			keyFindings.add(new KeyFinding(finding.findingId(), finding.subQuestionId(), finding.statement(),
					finding.type(), finding.confidence(), ids));
		}
		List<EvidenceConflict> conflicts = new ArrayList<>();
		for (EvidenceConflict conflict : analysis.conflicts()) {
			List<String> a = conflict.sideA().evidenceIds().stream().filter(verified::contains).toList();
			List<String> b = conflict.sideB().evidenceIds().stream().filter(verified::contains).toList();
			if (a.isEmpty() || b.isEmpty()) {
				warnings.add("Conflict " + conflict.conflictId() + " removed: a side has no verifiable citation");
				continue;
			}
			conflicts.add(new EvidenceConflict(conflict.conflictId(), conflict.subQuestionId(),
					conflict.description(), new ConflictSide(conflict.sideA().statement(), a),
					new ConflictSide(conflict.sideB().statement(), b), conflict.uncertaintyNote()));
		}

		List<ReportQuestion> questions = questionStatuses(plan, keyFindings, conflicts);
		EvidenceAssessment assessment = analysis.overallEvidenceAssessment();
		if (keyFindings.isEmpty() && conflicts.isEmpty()) {
			assessment = EvidenceAssessment.INSUFFICIENT;
		}
		String scopeFacts = scopeFacts(plan, research);

		Narrative narrative;
		if (keyFindings.isEmpty() && conflicts.isEmpty()) {
			narrative = deterministicNarrative(plan, analysis, research, scopeFacts);
			warnings.add("No supported findings; report narrative generated deterministically without the LLM");
		}
		else {
			narrative = llmNarrative(plan, analysis, questions, keyFindings, conflicts, verified, scopeFacts,
					warnings);
		}

		String executiveSummary = narrative.executiveSummary();
		String conclusion = narrative.conclusion();
		if (assessment == EvidenceAssessment.INSUFFICIENT
				&& !executiveSummary.toLowerCase(Locale.ROOT).contains("insufficient")) {
			executiveSummary = INSUFFICIENT_STATEMENT + " " + executiveSummary;
		}
		List<String> unansweredIds = questions.stream()
			.filter(q -> q.status() == AnswerStatus.UNANSWERED)
			.map(ReportQuestion::subQuestionId)
			.toList();
		if (assessment != EvidenceAssessment.SUFFICIENT && !unansweredIds.isEmpty()) {
			conclusion = conclusion + " Not answered by the available documents: " + String.join(", ", unansweredIds)
					+ ".";
		}

		Set<String> cited = new HashSet<>(narrative.citedIds());
		keyFindings.forEach(f -> cited.addAll(f.citations()));
		conflicts.forEach(c -> {
			cited.addAll(c.sideA().evidenceIds());
			cited.addAll(c.sideB().evidenceIds());
		});
		List<SourceCitation> sources = cited.stream()
			.filter(verified::contains)
			.sorted(Comparator.comparingInt(ReportGeneratorAgent::evidenceNumber))
			.map(citations::get)
			.toList();

		InvestigationReport report = new InvestigationReport(plan.originalQuestion(), executiveSummary,
				narrative.investigationScope(), questions, keyFindings, narrative.detailedAnalysis(), conflicts,
				analysis.evidenceGaps(), conclusion, assessment, sources,
				limitations(sources, conflicts, unverified, assessment), null);
		return new AgentResult<>(report.withMarkdown(renderer.render(report)), narrative.usage(), warnings);
	}

	private Narrative llmNarrative(InvestigationPlan plan, EvidenceAnalysis analysis, List<ReportQuestion> questions,
			List<KeyFinding> findings, List<EvidenceConflict> conflicts, Set<String> verified, String scopeFacts,
			List<String> warnings) {
		Map<String, Object> variables = Map.of("question", plan.originalQuestion(), "assessment",
				analysis.overallEvidenceAssessment(), "assessmentRationale",
				TextUtils.isBlank(analysis.assessmentRationale()) ? "(none)" : analysis.assessmentRationale(),
				"subQuestions",
				EvidencePromptFormatter.bulletList(questions.stream()
					.map(q -> q.subQuestionId() + ": " + q.question() + " [" + q.status() + "]")
					.toList()),
				"findings",
				EvidencePromptFormatter.bulletList(findings.stream()
					.map(f -> f.findingId() + " (" + f.subQuestionId() + ", " + f.type() + ", " + f.confidence()
							+ "): " + f.statement() + " evidence: " + f.citations())
					.toList()),
				"conflicts",
				EvidencePromptFormatter.bulletList(conflicts.stream()
					.map(c -> c.conflictId() + " (" + c.subQuestionId() + "): " + c.description() + " | A: "
							+ c.sideA().statement() + " " + c.sideA().evidenceIds() + " | B: "
							+ c.sideB().statement() + " " + c.sideB().evidenceIds())
					.toList()),
				"gaps", EvidencePromptFormatter.bulletList(gapLines(analysis)), "evidence",
				EvidencePromptFormatter.evidence(analysis.research()
					.evidence()
					.stream()
					.filter(e -> verified.contains(e.evidenceId()))
					.toList(), llmProperties.maxEvidenceCharsPerItem()));
		LlmRequest request = new LlmRequest("report-generation", prompts.render("report-system", variables),
				prompts.render("report-user", variables));
		LlmResponse<ReportLlmOutput> response = llmClient.generate(request, ReportLlmOutput.class);
		ReportLlmOutput out = response.content();

		Set<String> cited = new LinkedHashSet<>();
		List<String> removed = new ArrayList<>();
		CitationValidator.SanitizedText summary = sanitize(out.executiveSummary(), verified, cited, removed);
		CitationValidator.SanitizedText scope = sanitize(out.investigationScope(), verified, cited, removed);
		CitationValidator.SanitizedText detail = sanitize(out.detailedAnalysis(), verified, cited, removed);
		CitationValidator.SanitizedText conclusion = sanitize(out.conclusion(), verified, cited, removed);
		if (!removed.isEmpty()) {
			warnings.add("Removed invalid citations from the report narrative: " + new LinkedHashSet<>(removed));
		}
		if (cited.isEmpty()) {
			throw new AgentOutputValidationException(
					"Report narrative contains no valid evidence citations although supported findings exist",
					removed.isEmpty() ? List.of() : List.of("invalid citations: " + removed));
		}
		String scopeText = TextUtils.isBlank(scope.text()) ? scopeFacts : scopeFacts + " " + scope.text();
		return new Narrative(summary.text(), scopeText, detail.text(), conclusion.text(), cited, response.usage());
	}

	private CitationValidator.SanitizedText sanitize(String text, Set<String> allowed, Set<String> cited,
			List<String> removed) {
		CitationValidator.SanitizedText result = citationValidator.sanitize(text, allowed);
		cited.addAll(result.citedIds());
		removed.addAll(result.removedIds());
		return result;
	}

	private static Narrative deterministicNarrative(InvestigationPlan plan, EvidenceAnalysis analysis,
			ResearchResult research, String scopeFacts) {
		String reason = research.hasEvidence()
				? "The retrieved passages did not support an answer to any of the " + plan.subQuestions().size()
						+ " investigation sub-questions."
				: "No relevant passages were found in the " + research.documentsSearched()
						+ " searched document(s) for any of the " + plan.subQuestions().size()
						+ " investigation sub-questions.";
		String summary = INSUFFICIENT_STATEMENT + " " + reason
				+ " No conclusions are drawn because they would not be supported by document evidence.";
		String detail = analysis.unansweredQuestions()
			.stream()
			.map(u -> u.subQuestionId() + " - " + u.question() + ": " + u.reason())
			.collect(Collectors.joining("\n"));
		String conclusion = "DocuMind cannot answer \"" + TextUtils.singleLine(plan.originalQuestion())
				+ "\" from the uploaded documents. Upload documents that cover this topic or rephrase the question "
				+ "using terms that appear in the documents.";
		return new Narrative(summary, scopeFacts, detail, conclusion, Set.of(), null);
	}

	private static List<ReportQuestion> questionStatuses(InvestigationPlan plan, List<KeyFinding> findings,
			List<EvidenceConflict> conflicts) {
		Set<String> conflicting = conflicts.stream().map(EvidenceConflict::subQuestionId).collect(Collectors.toSet());
		Set<String> answered = findings.stream().map(KeyFinding::subQuestionId).collect(Collectors.toSet());
		List<ReportQuestion> questions = new ArrayList<>();
		for (SubQuestion sq : plan.subQuestions()) {
			AnswerStatus status = conflicting.contains(sq.id()) ? AnswerStatus.CONFLICTING_EVIDENCE
					: answered.contains(sq.id()) ? AnswerStatus.ANSWERED : AnswerStatus.UNANSWERED;
			questions.add(new ReportQuestion(sq.id(), sq.question(), status));
		}
		return questions;
	}

	private static List<String> gapLines(EvidenceAnalysis analysis) {
		List<String> lines = new ArrayList<>();
		for (EvidenceGap gap : analysis.evidenceGaps()) {
			lines.add(gap.gapId() + (gap.subQuestionId() == null ? "" : " (" + gap.subQuestionId() + ")") + ": "
					+ gap.description());
		}
		for (UnansweredQuestion u : analysis.unansweredQuestions()) {
			lines.add("Unanswered " + u.subQuestionId() + ": " + u.question() + " - " + u.reason());
		}
		return lines;
	}

	private static String scopeFacts(InvestigationPlan plan, ResearchResult research) {
		long citedDocuments = research.evidence().stream().map(e -> e.documentId()).distinct().count();
		return "The investigation decomposed the question into %d sub-question(s) and searched %d document(s) (%d chunks) using %s retrieval; %d evidence passage(s) from %d document(s) were retrieved."
			.formatted(plan.subQuestions().size(), research.documentsSearched(), research.chunksSearched(),
					research.retrievalStrategy(), research.evidence().size(), citedDocuments);
	}

	private static List<String> limitations(List<SourceCitation> sources, List<EvidenceConflict> conflicts,
			List<String> unverified, EvidenceAssessment assessment) {
		List<String> limitations = new ArrayList<>();
		limitations.add("Evidence retrieval is keyword-based (BM25); passages that use different wording from the "
				+ "question may not have been retrieved.");
		if (sources.stream().anyMatch(s -> s.pageNumber() == null)) {
			limitations.add("Page numbers are unavailable for some sources (for example DOCX or TXT files); those "
					+ "citations are marked 'Page unavailable'.");
		}
		if (!conflicts.isEmpty()) {
			limitations.add("Conflicting statements are reported as found in the documents and were not resolved.");
		}
		if (!unverified.isEmpty()) {
			limitations.add(unverified.size() + " retrieved passage(s) could not be verified and were excluded.");
		}
		if (assessment != EvidenceAssessment.SUFFICIENT) {
			limitations.add("The evidence assessment is " + assessment
					+ "; conclusions are limited to what the documents support.");
		}
		limitations.add("Findings and narrative were produced by an LLM from the retrieved passages and validated "
				+ "against evidence IDs; review the cited passages before relying on them for critical decisions.");
		return limitations;
	}

	private static int evidenceNumber(String evidenceId) {
		try {
			return Integer.parseInt(evidenceId.substring(1));
		}
		catch (NumberFormatException ex) {
			return Integer.MAX_VALUE;
		}
	}

	@Override
	public String describeInput(ReportInput input) {
		EvidenceAnalysis a = input.analysis();
		return "%s analysis: %d findings, %d conflicts, %d gaps, %d evidence items".formatted(
				a.overallEvidenceAssessment(), a.supportedFindings().size(), a.conflicts().size(),
				a.evidenceGaps().size(), a.research().evidence().size());
	}

	@Override
	public String describeOutput(InvestigationReport report) {
		return "%s report: %d key findings, %d conflicts, %d sources cited".formatted(report.evidenceAssessment(),
				report.keyFindings().size(), report.conflicts().size(), report.sources().size());
	}

}
