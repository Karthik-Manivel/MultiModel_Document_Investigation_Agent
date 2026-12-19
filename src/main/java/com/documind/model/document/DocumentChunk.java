package com.documind.model.document;

/**
 * A retrievable slice of a document. {@code pageNumber} is {@code null} when the page is unknown; it is never guessed.
 */
public record DocumentChunk(String chunkId, String documentId, String documentName, Integer pageNumber, int sequence,
		String content) {
}
