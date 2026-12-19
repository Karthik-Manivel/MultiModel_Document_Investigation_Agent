package com.documind.model.report;

/**
 * A citation built from retrieved evidence (never from LLM text) and verified against the stored document chunks.
 */
public record SourceCitation(String evidenceId, String documentId, String documentName, Integer pageNumber,
		String pageLabel, String chunkId, String passage, double relevanceScore, boolean verified) {
}
