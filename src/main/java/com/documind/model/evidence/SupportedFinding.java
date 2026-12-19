package com.documind.model.evidence;

import java.util.List;

public record SupportedFinding(String findingId, String subQuestionId, String statement, FindingType type,
		ConfidenceLevel confidence, List<String> evidenceIds) {

	public SupportedFinding {
		evidenceIds = evidenceIds == null ? List.of() : List.copyOf(evidenceIds);
	}

}
