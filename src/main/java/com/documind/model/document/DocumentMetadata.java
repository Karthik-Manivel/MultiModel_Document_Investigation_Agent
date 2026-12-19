package com.documind.model.document;

import java.time.Instant;

public record DocumentMetadata(String documentId, String filename, String contentType, long fileSize,
		Instant uploadedAt, DocumentIngestionStatus status, boolean pageNumbersAvailable, Integer pageCount,
		int characterCount, int chunkCount, boolean contentTruncated) {
}
