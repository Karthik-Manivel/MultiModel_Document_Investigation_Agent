package com.documind.exception;

import org.springframework.http.HttpStatus;

public enum ErrorCode {

	INVALID_REQUEST(HttpStatus.BAD_REQUEST),
	INVALID_DOCUMENT(HttpStatus.BAD_REQUEST),
	DOCUMENT_NOT_FOUND(HttpStatus.NOT_FOUND),
	INVESTIGATION_NOT_FOUND(HttpStatus.NOT_FOUND),
	FILE_TOO_LARGE(HttpStatus.PAYLOAD_TOO_LARGE),
	UNSUPPORTED_DOCUMENT_FORMAT(HttpStatus.UNSUPPORTED_MEDIA_TYPE),
	DOCUMENT_PROCESSING_FAILED(HttpStatus.UNPROCESSABLE_CONTENT),
	NO_DOCUMENTS_AVAILABLE(HttpStatus.UNPROCESSABLE_CONTENT),
	INVALID_LLM_OUTPUT(HttpStatus.UNPROCESSABLE_CONTENT),
	AGENT_OUTPUT_INVALID(HttpStatus.UNPROCESSABLE_CONTENT),
	LLM_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE),
	LLM_TIMEOUT(HttpStatus.SERVICE_UNAVAILABLE),
	INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR);

	private final HttpStatus httpStatus;

	ErrorCode(HttpStatus httpStatus) {
		this.httpStatus = httpStatus;
	}

	public HttpStatus httpStatus() {
		return httpStatus;
	}

}
