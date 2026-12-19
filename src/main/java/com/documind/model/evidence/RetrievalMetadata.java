package com.documind.model.evidence;

import java.util.List;

public record RetrievalMetadata(String retriever, String chunkId, int chunkSequence, int rank, double rawScore,
		List<String> matchedTerms, String query) {

	public RetrievalMetadata {
		matchedTerms = matchedTerms == null ? List.of() : List.copyOf(matchedTerms);
	}

}
