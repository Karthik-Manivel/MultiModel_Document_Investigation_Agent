package com.documind.agent;

import com.documind.model.agent.AgentName;
import com.documind.model.agent.AgentResult;

/**
 * Contract shared by all DocuMind agents: one responsibility, a typed input and a typed, validated output. Agents are
 * stateless; the orchestrator owns sequencing, retries and tracing.
 *
 * @param <I> input contract
 * @param <O> output contract
 */
public interface Agent<I, O> {

	AgentName name();

	/**
	 * Executes the agent once. Throws a {@link com.documind.exception.DocuMindException}; retryable failures may be
	 * retried by the executor.
	 */
	AgentResult<O> execute(I input);

	/** Short, log-safe description of the input for the execution trace. */
	String describeInput(I input);

	/** Short, log-safe description of the output for the execution trace. */
	String describeOutput(O output);

}
