package com.documind.exception;

import java.util.List;

/** An agent produced structurally valid output that violates business rules (for example unknown evidence IDs). */
public class AgentOutputValidationException extends DocuMindException {

	public AgentOutputValidationException(String message, List<String> details) {
		super(ErrorCode.AGENT_OUTPUT_INVALID, message, true, details, null);
	}

}
