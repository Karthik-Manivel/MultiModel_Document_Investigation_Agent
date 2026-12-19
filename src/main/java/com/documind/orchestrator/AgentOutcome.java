package com.documind.orchestrator;

import com.documind.exception.AgentExecutionException;
import com.documind.model.agent.AgentExecutionTrace;

/** Result of running an agent through the {@link AgentExecutor}: either an output or a failure, always a trace. */
public record AgentOutcome<O>(O output, AgentExecutionTrace trace, AgentExecutionException failure) {

	public boolean succeeded() {
		return failure == null;
	}

}
