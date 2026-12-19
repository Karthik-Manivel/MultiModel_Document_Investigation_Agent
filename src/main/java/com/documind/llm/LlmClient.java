package com.documind.llm;

/**
 * Provider-neutral LLM access. Implementations return parsed, schema-validated structured output or throw a
 * {@link com.documind.exception.DocuMindException} whose {@code retryable} flag tells the agent executor whether a
 * retry can help.
 */
public interface LlmClient {

	<T> LlmResponse<T> generate(LlmRequest request, Class<T> responseType);

}
