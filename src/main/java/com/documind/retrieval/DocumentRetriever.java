package com.documind.retrieval;

import com.documind.model.document.DocumentChunk;
import java.util.Collection;
import java.util.List;

/**
 * Retrieval abstraction. The initial implementation is keyword-based (BM25); a semantic or pgvector-backed
 * implementation can replace it without changing the agents.
 */
public interface DocumentRetriever {

	void index(String documentId, List<DocumentChunk> chunks);

	void remove(String documentId);

	/** Returns de-duplicated chunks ranked by relevance, limited to {@code topK} and the relevance threshold. */
	List<RetrievedChunk> retrieve(RetrievalQuery query);

	int indexedDocumentCount();

	/** Number of searchable chunks, restricted to {@code documentIds} when not empty. */
	int indexedChunkCount(Collection<String> documentIds);

	String strategyName();

}
