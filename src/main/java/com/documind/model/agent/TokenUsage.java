package com.documind.model.agent;

/**
 * Token counts reported by the LLM provider. Individual values are {@code null} when the provider does not report them.
 */
public record TokenUsage(Integer promptTokens, Integer completionTokens, Integer totalTokens) {

	public static TokenUsage combine(TokenUsage a, TokenUsage b) {
		if (a == null) {
			return b;
		}
		if (b == null) {
			return a;
		}
		return new TokenUsage(sum(a.promptTokens, b.promptTokens), sum(a.completionTokens, b.completionTokens),
				sum(a.totalTokens, b.totalTokens));
	}

	private static Integer sum(Integer x, Integer y) {
		if (x == null) {
			return y;
		}
		return y == null ? x : x + y;
	}

}
