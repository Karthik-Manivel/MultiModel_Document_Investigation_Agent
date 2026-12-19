package com.documind.exception;

public class InvalidDocumentException extends DocuMindException {

	public InvalidDocumentException(String message) {
		super(ErrorCode.INVALID_DOCUMENT, message);
	}

}
