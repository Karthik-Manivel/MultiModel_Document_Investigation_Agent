package com.documind.retrieval;

import java.util.Set;

/**
 * @param documentIds restricts the search to these documents; empty means all indexed documents
 */
public record RetrievalQuery(String text, int topK, double minRelevance, Set<String> documentIds) {

	public RetrievalQuery {
		if (topK < 1) {
			throw new IllegalArgumentException("topK must be >= 1");
		}
		documentIds = documentIds == null ? Set.of() : Set.copyOf(documentIds);
	}

}
