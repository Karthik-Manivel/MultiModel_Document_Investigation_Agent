package com.documind.exception;

import java.util.List;

/**
 * Base application exception. {@code retryable} marks transient failures that an agent executor may retry.
 */
public class DocuMindException extends RuntimeException {

	private final ErrorCode errorCode;

	private final boolean retryable;

	private final List<String> details;

	public DocuMindException(ErrorCode errorCode, String message) {
		this(errorCode, message, false, List.of(), null);
	}

	public DocuMindException(ErrorCode errorCode, String message, boolean retryable, List<String> details,
			Throwable cause) {
		super(message, cause);
		this.errorCode = errorCode;
		this.retryable = retryable;
		this.details = details == null ? List.of() : List.copyOf(details);
	}

	public ErrorCode errorCode() {
		return errorCode;
	}

	public boolean retryable() {
		return retryable;
	}

	public List<String> details() {
		return details;
	}

}
