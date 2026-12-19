package com.documind.model.response;

import com.documind.model.document.DocumentIngestionStatus;
import com.documind.model.document.DocumentMetadata;

public record DocumentUploadResponse(String documentId, String filename, DocumentIngestionStatus status,
		String contentType, long fileSize, int chunkCount, boolean pageNumbersAvailable) {

	public static DocumentUploadResponse from(DocumentMetadata m) {
		return new DocumentUploadResponse(m.documentId(), m.filename(), m.status(), m.contentType(), m.fileSize(),
				m.chunkCount(), m.pageNumbersAvailable());
	}

}
