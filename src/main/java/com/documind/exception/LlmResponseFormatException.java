package com.documind.exception;

import java.util.List;

/** The LLM answered, but not with parseable JSON matching the expected schema. Retryable. */
public class LlmResponseFormatException extends DocuMindException {

	public LlmResponseFormatException(String message, List<String> details, Throwable cause) {
		super(ErrorCode.INVALID_LLM_OUTPUT, message, true, details, cause);
	}

}
