package com.documind.exception;

import java.util.List;

/** The LLM provider is not configured, unreachable, rate-limited or rejected the call. */
public class LlmUnavailableException extends DocuMindException {

	public LlmUnavailableException(String message, boolean retryable, Throwable cause) {
		super(ErrorCode.LLM_UNAVAILABLE, message, retryable, List.of(), cause);
	}

}
