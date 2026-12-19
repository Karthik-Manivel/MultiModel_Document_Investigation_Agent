package com.documind.exception;

public class NoDocumentsAvailableException extends DocuMindException {

	public NoDocumentsAvailableException(String message) {
		super(ErrorCode.NO_DOCUMENTS_AVAILABLE, message);
	}

}
