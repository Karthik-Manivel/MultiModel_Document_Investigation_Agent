package com.documind.validation;

import static com.documind.TestFixtures.evidence;
import static com.documind.TestFixtures.plan;
import static com.documind.TestFixtures.research;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import com.documind.agent.output.AnalystLlmOutput;
import com.documind.agent.output.AnalystLlmOutput.Conflict;
import com.documind.agent.output.AnalystLlmOutput.Finding;
import com.documind.agent.output.AnalystLlmOutput.Side;
import com.documind.exception.AgentOutputValidationException;
import com.documind.model.evidence.ConfidenceLevel;
import com.documind.model.evidence.EvidenceAnalysis;
import com.documind.model.evidence.EvidenceAssessment;
import com.documind.model.evidence.EvidenceGap;
import com.documind.model.evidence.FindingType;
import com.documind.model.evidence.ResearchResult;
import com.documind.model.evidence.SupportedFinding;
import com.documind.model.evidence.UnansweredQuestion;
import com.documind.model.investigation.InvestigationPlan;
import org.junit.jupiter.api.Test;

class EvidenceAnalysisValidatorTest {

	private final EvidenceAnalysisValidator validator = new EvidenceAnalysisValidator();

	private final InvestigationPlan plan = plan("What are the technical risks?", "What are the financial risks?");

	private final ResearchResult research = research(plan,
			evidence("E1", "SQ1", "doc-a", null, "Data consistency is the main technical risk."),
			evidence("E2", "SQ2", "doc-b", 2, "Infrastructure costs rise by 35 percent."),
			evidence("E3", "SQ2", "doc-c", 1, "Costs stayed within budget."));

	@Test
	void findingsCitingOnlyUnknownEvidenceAreRejectedAndKnownIdsNormalized() {
		AnalystLlmOutput output = analysis(List.of(finding("SQ1", "Consistency is a risk", "e1", "E9"),
				finding("SQ2", "Invented claim", "E42")), List.of(), EvidenceAssessment.PARTIALLY_SUFFICIENT);

		EvidenceAnalysis analysis = validator.validate(plan, research, output);

		assertThat(analysis.supportedFindings()).singleElement().satisfies(f -> {
			assertThat(f.findingId()).isEqualTo("F1");
			assertThat(f.evidenceIds()).containsExactly("E1");
		});
		assertThat(analysis.validationWarnings()).anyMatch(w -> w.contains("unknown evidence IDs [E9]"))
			.anyMatch(w -> w.startsWith("Rejected finding without valid evidence: Invented claim"));
	}

	@Test
	void outputWhereEveryClaimIsUnsupportedIsRejectedAsRetryable() {
		AnalystLlmOutput output = analysis(List.of(finding("SQ1", "Invented", "E7")),
				List.of(conflict("SQ2", List.of("E2"), List.of("E8"))), EvidenceAssessment.SUFFICIENT);

		assertThatThrownBy(() -> validator.validate(plan, research, output))
			.isInstanceOfSatisfying(AgentOutputValidationException.class, ex -> assertThat(ex.retryable()).isTrue());
	}

	@Test
	void conflictsNeedValidEvidenceOnBothSides() {
		AnalystLlmOutput output = analysis(List.of(finding("SQ1", "Consistency is a risk", "E1")),
				List.of(conflict("SQ2", List.of("E2"), List.of("E99")), conflict("sq2", List.of("E2"), List.of("E3"))),
				EvidenceAssessment.SUFFICIENT);

		EvidenceAnalysis analysis = validator.validate(plan, research, output);

		assertThat(analysis.conflicts()).singleElement().satisfies(c -> {
			assertThat(c.conflictId()).isEqualTo("C1");
			assertThat(c.subQuestionId()).isEqualTo("SQ2");
			assertThat(c.sideA().evidenceIds()).containsExactly("E2");
			assertThat(c.sideB().evidenceIds()).containsExactly("E3");
			assertThat(c.uncertaintyNote()).isNotBlank();
		});
		assertThat(analysis.validationWarnings())
			.anyMatch(w -> w.startsWith("Rejected conflict without valid evidence on both sides"));
		assertThat(analysis.overallEvidenceAssessment()).isEqualTo(EvidenceAssessment.SUFFICIENT);
	}

	@Test
	void assessmentIsCappedByValidatedCoverageAndUnansweredQuestionsGetGaps() {
		AnalystLlmOutput output = analysis(List.of(finding("SQ1", "Consistency is a risk", "E1")), List.of(),
				EvidenceAssessment.SUFFICIENT);

		EvidenceAnalysis analysis = validator.validate(plan, research, output);

		assertThat(analysis.overallEvidenceAssessment()).isEqualTo(EvidenceAssessment.PARTIALLY_SUFFICIENT);
		assertThat(analysis.unansweredQuestions()).extracting(UnansweredQuestion::subQuestionId).containsExactly("SQ2");
		assertThat(analysis.evidenceGaps()).extracting(EvidenceGap::subQuestionId).containsExactly("SQ2");
		assertThat(analysis.validationWarnings())
			.anyMatch(w -> w.startsWith("Assessment lowered from SUFFICIENT to PARTIALLY_SUFFICIENT"));
		assertThat(analysis.assessmentRationale()).startsWith("Validated evidence supports 1 of 2 sub-questions.");
	}

	@Test
	void noValidatedClaimsMeansInsufficientWhateverTheLlmSays() {
		EvidenceAnalysis analysis = validator.validate(plan, research,
				analysis(List.of(), List.of(), EvidenceAssessment.SUFFICIENT));

		assertThat(analysis.overallEvidenceAssessment()).isEqualTo(EvidenceAssessment.INSUFFICIENT);
		assertThat(analysis.unansweredQuestions()).hasSize(2);
	}

	@Test
	void missingFindingDetailsGetConservativeDefaultsAndSubQuestionFromEvidence() {
		AnalystLlmOutput output = analysis(
				List.of(new Finding("SQ-unknown", "Costs rise", null, null, List.of("E2"))), List.of(), null);

		SupportedFinding finding = validator.validate(plan, research, output).supportedFindings().getFirst();

		assertThat(finding.subQuestionId()).isEqualTo("SQ2");
		assertThat(finding.type()).isEqualTo(FindingType.INTERPRETATION);
		assertThat(finding.confidence()).isEqualTo(ConfidenceLevel.LOW);
	}

	@Test
	void noEvidenceProducesInsufficientAnalysisWithGapPerSubQuestion() {
		EvidenceAnalysis analysis = validator.noEvidence(plan, research(plan));

		assertThat(analysis.overallEvidenceAssessment()).isEqualTo(EvidenceAssessment.INSUFFICIENT);
		assertThat(analysis.supportedFindings()).isEmpty();
		assertThat(analysis.evidenceGaps()).extracting(EvidenceGap::subQuestionId).containsExactly("SQ1", "SQ2");
		assertThat(analysis.unansweredQuestions()).hasSize(2);
	}

	private static Finding finding(String subQuestionId, String statement, String... evidenceIds) {
		return new Finding(subQuestionId, statement, FindingType.FACT, ConfidenceLevel.HIGH, List.of(evidenceIds));
	}

	private static Conflict conflict(String subQuestionId, List<String> sideA, List<String> sideB) {
		return new Conflict(subQuestionId, "Reports disagree on cost", new Side("Costs rose", sideA),
				new Side("Costs stayed flat", sideB), null);
	}

	private static AnalystLlmOutput analysis(List<Finding> findings, List<Conflict> conflicts,
			EvidenceAssessment assessment) {
		return new AnalystLlmOutput(findings, conflicts, null, null, assessment, "rationale");
	}

}
