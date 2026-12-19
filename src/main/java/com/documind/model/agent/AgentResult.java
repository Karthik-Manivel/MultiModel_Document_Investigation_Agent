package com.documind.model.agent;

import java.util.List;

/**
 * Output of a single agent execution plus observability data (token usage and validation warnings).
 */
public record AgentResult<T>(T output, TokenUsage tokenUsage, List<String> warnings) {

	public AgentResult {
		warnings = warnings == null ? List.of() : List.copyOf(warnings);
	}

	public static <T> AgentResult<T> of(T output) {
		return new AgentResult<>(output, null, List.of());
	}

}
