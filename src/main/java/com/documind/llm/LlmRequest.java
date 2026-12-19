package com.documind.llm;

/**
 * @param operation short name used in logs and error messages, e.g. "investigation-planning"
 */
public record LlmRequest(String operation, String systemPrompt, String userPrompt) {
}
