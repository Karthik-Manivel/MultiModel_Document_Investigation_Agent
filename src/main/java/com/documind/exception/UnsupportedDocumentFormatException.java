package com.documind.exception;

public class UnsupportedDocumentFormatException extends DocuMindException {

	public UnsupportedDocumentFormatException(String message) {
		super(ErrorCode.UNSUPPORTED_DOCUMENT_FORMAT, message);
	}

}
