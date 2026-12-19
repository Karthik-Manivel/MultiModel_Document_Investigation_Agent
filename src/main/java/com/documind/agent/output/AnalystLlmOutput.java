package com.documind.agent.output;

import java.util.List;

import com.documind.model.evidence.ConfidenceLevel;
import com.documind.model.evidence.EvidenceAssessment;
import com.documind.model.evidence.FindingType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** Raw analyst output as returned by the LLM (before evidence/citation validation). */
public record AnalystLlmOutput(
		List<@Valid Finding> findings,
		List<@Valid Conflict> conflicts,
		List<@Valid Gap> evidenceGaps,
		List<@Valid Unanswered> unansweredQuestions,
		@NotNull(message = "must be one of SUFFICIENT, PARTIALLY_SUFFICIENT, INSUFFICIENT") EvidenceAssessment overallEvidenceAssessment,
		String assessmentRationale) {

	public AnalystLlmOutput {
		findings = findings == null ? List.of() : findings;
		conflicts = conflicts == null ? List.of() : conflicts;
		evidenceGaps = evidenceGaps == null ? List.of() : evidenceGaps;
		unansweredQuestions = unansweredQuestions == null ? List.of() : unansweredQuestions;
	}

	public record Finding(String subQuestionId, @NotBlank String statement, FindingType type,
			ConfidenceLevel confidence, List<String> evidenceIds) {
	}

	public record Side(String statement, List<String> evidenceIds) {
	}

	public record Conflict(String subQuestionId, @NotBlank String description, @NotNull Side sideA,
			@NotNull Side sideB, String uncertaintyNote) {
	}

	public record Gap(String subQuestionId, @NotBlank String description) {
	}

	public record Unanswered(String subQuestionId, String reason) {
	}

}
