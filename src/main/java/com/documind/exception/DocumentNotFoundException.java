package com.documind.exception;

public class DocumentNotFoundException extends DocuMindException {

	public DocumentNotFoundException(String id) {
		super(ErrorCode.DOCUMENT_NOT_FOUND, "Document not found: " + id);
	}

}
