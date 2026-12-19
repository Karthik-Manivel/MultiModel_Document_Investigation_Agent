package com.documind.model.agent;

import com.documind.exception.ErrorCode;
import java.time.Instant;
import java.util.List;

public record AgentExecutionTrace(AgentName agent, String agentName, AgentExecutionStatus status, Instant startedAt,
		Instant endedAt, Long durationMs, String inputSummary, String outputSummary, int attempts, int retryCount,
		List<AttemptFailure> failedAttempts, ErrorCode errorCode, String errorMessage, TokenUsage tokenUsage,
		List<String> warnings) {

	public AgentExecutionTrace {
		failedAttempts = failedAttempts == null ? List.of() : List.copyOf(failedAttempts);
		warnings = warnings == null ? List.of() : List.copyOf(warnings);
	}

	public static AgentExecutionTrace skipped(AgentName agent, String reason) {
		return new AgentExecutionTrace(agent, agent.displayName(), AgentExecutionStatus.SKIPPED, null, null, null, null,
				reason, 0, 0, List.of(), null, null, null, List.of());
	}

}
