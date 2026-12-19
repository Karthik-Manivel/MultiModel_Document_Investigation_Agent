package com.documind.exception;

import com.documind.model.agent.AgentName;

/** Final failure of an agent after retries were exhausted or a permanent error occurred. */
public class AgentExecutionException extends DocuMindException {

	private final AgentName agent;

	public AgentExecutionException(AgentName agent, DocuMindException cause) {
		super(cause.errorCode(), agent.displayName() + " failed: " + cause.getMessage(), false, cause.details(), cause);
		this.agent = agent;
	}

	public AgentName agent() {
		return agent;
	}

}
