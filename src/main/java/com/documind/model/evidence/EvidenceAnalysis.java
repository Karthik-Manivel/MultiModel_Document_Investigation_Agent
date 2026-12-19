package com.documind.model.evidence;

import java.util.List;

/**
 * Validated analysis. Carries the underlying {@link ResearchResult} so downstream agents can only cite evidence that
 * was actually retrieved.
 */
public record EvidenceAnalysis(List<SupportedFinding> supportedFindings, List<EvidenceConflict> conflicts,
		List<EvidenceGap> evidenceGaps, List<UnansweredQuestion> unansweredQuestions,
		EvidenceAssessment overallEvidenceAssessment, String assessmentRationale, List<String> validationWarnings,
		ResearchResult research) {

	public EvidenceAnalysis {
		supportedFindings = List.copyOf(supportedFindings);
		conflicts = List.copyOf(conflicts);
		evidenceGaps = List.copyOf(evidenceGaps);
		unansweredQuestions = List.copyOf(unansweredQuestions);
		validationWarnings = validationWarnings == null ? List.of() : List.copyOf(validationWarnings);
	}

}
