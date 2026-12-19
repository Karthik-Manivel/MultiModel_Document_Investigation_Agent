package com.documind.exception;

import java.util.List;

public class DocumentProcessingException extends DocuMindException {

	public DocumentProcessingException(String message, Throwable cause) {
		super(ErrorCode.DOCUMENT_PROCESSING_FAILED, message, false, List.of(), cause);
	}

}
