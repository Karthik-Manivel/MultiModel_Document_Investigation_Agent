package com.documind.retrieval;

import com.documind.model.document.DocumentChunk;
import java.util.List;

/**
 * @param score raw retrieval score (BM25 for the local retriever)
 * @param relevance score normalized to 0..1 against the best achievable score for the query
 */
public record RetrievedChunk(DocumentChunk chunk, double score, double relevance, List<String> matchedTerms,
		int rank) {
}
