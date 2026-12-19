package com.documind.llm;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;

import com.documind.exception.DocuMindException;
import com.documind.exception.LlmTimeoutException;
import com.documind.exception.LlmUnavailableException;
import com.documind.util.SecretRedactor;
import com.google.genai.errors.ApiException;
import com.openai.errors.OpenAIIoException;
import com.openai.errors.OpenAIServiceException;

import org.springframework.ai.retry.NonTransientAiException;
import org.springframework.ai.retry.TransientAiException;
import org.springframework.stereotype.Component;

/**
 * Maps provider exceptions to DocuMind exceptions. HTTP 408/429/5xx and I/O errors are transient (retryable); other
 * 4xx errors (bad key, unknown model, invalid request) are permanent. Messages are redacted before they can reach
 * logs, traces or API responses.
 */
@Component
public class LlmErrorClassifier {

	private final SecretRedactor redactor;

	public LlmErrorClassifier(SecretRedactor redactor) {
		this.redactor = redactor;
	}

	public DocuMindException classify(String operation, Throwable error) {
		if (error instanceof DocuMindException documind) {
			return documind;
		}
		Integer status = httpStatus(error);
		String detail = redactor.redact(rootMessage(error));
		if (status != null) {
			boolean transientStatus = status == 408 || status == 429 || status >= 500;
			String hint = switch (status) {
				case 400 -> " (check LLM_MODEL and the request)";
				case 401, 403 -> " (check LLM_API_KEY)";
				case 404 -> " (unknown model? check LLM_MODEL)";
				case 429 -> " (rate limited or quota exhausted)";
				default -> "";
			};
			if (status == 408 || status == 504) {
				return new LlmTimeoutException("LLM call '%s' timed out at the provider (HTTP %d)".formatted(operation,
						status));
			}
			return new LlmUnavailableException("LLM call '%s' failed with HTTP %d%s: %s".formatted(operation, status,
					hint, detail), transientStatus, null);
		}
		if (isTimeout(error)) {
			return new LlmTimeoutException("LLM call '%s' timed out: %s".formatted(operation, detail));
		}
		if (error instanceof TransientAiException || error instanceof OpenAIIoException || hasCause(error,
				IOException.class)) {
			return new LlmUnavailableException("LLM call '%s' failed transiently: %s".formatted(operation, detail),
					true, null);
		}
		if (error instanceof NonTransientAiException) {
			return new LlmUnavailableException("LLM call '%s' was rejected: %s".formatted(operation, detail), false,
					null);
		}
		return new LlmUnavailableException("LLM call '%s' failed: %s".formatted(operation, detail), false, null);
	}

	private static Integer httpStatus(Throwable error) {
		for (Throwable t = error; t != null; t = t.getCause()) {
			if (t instanceof ApiException api) {
				return api.code();
			}
			if (t instanceof OpenAIServiceException openai) {
				return openai.statusCode();
			}
			if (t.getCause() == t) {
				break;
			}
		}
		return null;
	}

	private static boolean isTimeout(Throwable error) {
		return hasCause(error, SocketTimeoutException.class) || hasCause(error, HttpTimeoutException.class)
				|| hasCause(error, java.util.concurrent.TimeoutException.class);
	}

	private static boolean hasCause(Throwable error, Class<? extends Throwable> type) {
		for (Throwable t = error; t != null; t = t.getCause()) {
			if (type.isInstance(t)) {
				return true;
			}
			if (t.getCause() == t) {
				break;
			}
		}
		return false;
	}

	private static String rootMessage(Throwable error) {
		Throwable root = error;
		while (root.getCause() != null && root.getCause() != root) {
			root = root.getCause();
		}
		String message = error.getMessage() != null ? error.getMessage() : root.getMessage();
		return message == null ? error.getClass().getSimpleName() : message;
	}

}
