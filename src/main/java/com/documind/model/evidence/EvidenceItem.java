package com.documind.model.evidence;

import java.util.List;

/**
 * A verbatim passage retrieved from an uploaded document. {@code passage} is always the original chunk text, never
 * LLM-generated. {@code subQuestionId} is the sub-question that first retrieved it; {@code relatedSubQuestionIds}
 * lists every sub-question it was retrieved for (duplicates are merged instead of repeated).
 */
public record EvidenceItem(String evidenceId, String documentId, String documentName, Integer pageNumber,
		String passage, String subQuestionId, List<String> relatedSubQuestionIds, double relevanceScore,
		RetrievalMetadata retrievalMetadata) {

	public EvidenceItem {
		relatedSubQuestionIds = relatedSubQuestionIds == null ? List.of() : List.copyOf(relatedSubQuestionIds);
	}

}
