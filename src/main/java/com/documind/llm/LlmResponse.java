package com.documind.llm;

import java.time.Duration;

import com.documind.model.agent.TokenUsage;

public record LlmResponse<T>(T content, String rawText, TokenUsage usage, String model, Duration latency) {
}
