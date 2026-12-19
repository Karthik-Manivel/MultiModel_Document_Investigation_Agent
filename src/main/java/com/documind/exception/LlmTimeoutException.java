package com.documind.exception;

import java.util.List;

public class LlmTimeoutException extends DocuMindException {

	public LlmTimeoutException(String message) {
		super(ErrorCode.LLM_TIMEOUT, message, true, List.of(), null);
	}

}
