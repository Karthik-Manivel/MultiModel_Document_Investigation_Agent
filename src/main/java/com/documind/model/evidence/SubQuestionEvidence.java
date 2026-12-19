package com.documind.model.evidence;

import java.util.List;

public record SubQuestionEvidence(String subQuestionId, String question, EvidenceStatus status,
		List<String> evidenceIds, String searchQuery) {

	public SubQuestionEvidence {
		evidenceIds = evidenceIds == null ? List.of() : List.copyOf(evidenceIds);
	}

}
