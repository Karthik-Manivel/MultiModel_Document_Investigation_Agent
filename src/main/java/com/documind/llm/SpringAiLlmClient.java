package com.documind.llm;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import com.documind.config.LlmProperties;
import com.documind.exception.LlmResponseFormatException;
import com.documind.exception.LlmTimeoutException;
import com.documind.exception.LlmUnavailableException;
import com.documind.model.agent.TokenUsage;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * {@link LlmClient} backed by the Spring AI {@link ChatModel} selected through {@code LLM_PROVIDER}. Each call is
 * bounded by {@code documind.llm.timeout}; retries are owned by the agent executor (Spring AI retries are disabled
 * in application.yml) so every attempt is visible in the execution trace.
 */
@Component
public class SpringAiLlmClient implements LlmClient {

	private static final Logger log = LoggerFactory.getLogger(SpringAiLlmClient.class);

	private final ObjectProvider<ChatModel> chatModelProvider;

	private final StructuredOutputParser outputParser;

	private final LlmErrorClassifier errorClassifier;

	private final LlmProperties properties;

	private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

	public SpringAiLlmClient(ObjectProvider<ChatModel> chatModelProvider, StructuredOutputParser outputParser,
			LlmErrorClassifier errorClassifier, LlmProperties properties) {
		this.chatModelProvider = chatModelProvider;
		this.outputParser = outputParser;
		this.errorClassifier = errorClassifier;
		this.properties = properties;
	}

	@Override
	public <T> LlmResponse<T> generate(LlmRequest request, Class<T> responseType) {
		ChatModel chatModel = chatModelProvider.getIfAvailable();
		if (chatModel == null) {
			throw new LlmUnavailableException("No LLM is configured (LLM_PROVIDER=" + properties.provider()
					+ "). Set LLM_PROVIDER and LLM_API_KEY - see README 'Configuration'", false, null);
		}
		Prompt prompt = new Prompt(List.of(new SystemMessage(request.systemPrompt()),
				new UserMessage(request.userPrompt())));
		long start = System.nanoTime();
		ChatResponse response = callWithTimeout(chatModel, prompt, request.operation());
		Duration latency = Duration.ofNanos(System.nanoTime() - start);

		String text = response == null || response.getResult() == null || response.getResult().getOutput() == null
				? null : response.getResult().getOutput().getText();
		TokenUsage usage = usage(response);
		String model = response != null && response.getMetadata() != null ? response.getMetadata().getModel() : null;
		log.info("LLM call '{}' finished in {} ms (model={}, tokens={})", request.operation(), latency.toMillis(),
				model, usage == null ? "n/a" : usage.totalTokens());
		if (text == null) {
			throw new LlmResponseFormatException("LLM returned no content for '" + request.operation()
					+ "' (possibly blocked by a safety filter)", List.of(), null);
		}
		T content = outputParser.parse(request.operation(), text, responseType);
		return new LlmResponse<>(content, text, usage, model, latency);
	}

	private ChatResponse callWithTimeout(ChatModel chatModel, Prompt prompt, String operation) {
		var mdc = MDC.getCopyOfContextMap();
		Future<ChatResponse> future = executor.submit(() -> {
			if (mdc != null) {
				MDC.setContextMap(mdc);
			}
			try {
				return chatModel.call(prompt);
			}
			finally {
				MDC.clear();
			}
		});
		try {
			return future.get(properties.timeout().toMillis(), TimeUnit.MILLISECONDS);
		}
		catch (TimeoutException ex) {
			future.cancel(true);
			throw new LlmTimeoutException("LLM call '%s' exceeded the %d s timeout (documind.llm.timeout)"
				.formatted(operation, properties.timeout().toSeconds()));
		}
		catch (InterruptedException ex) {
			future.cancel(true);
			Thread.currentThread().interrupt();
			throw new LlmUnavailableException("LLM call '" + operation + "' was interrupted", false, ex);
		}
		catch (ExecutionException ex) {
			throw errorClassifier.classify(operation, ex.getCause() != null ? ex.getCause() : ex);
		}
	}

	private static TokenUsage usage(ChatResponse response) {
		if (response == null || response.getMetadata() == null) {
			return null;
		}
		Usage usage = response.getMetadata().getUsage();
		if (usage == null) {
			return null;
		}
		return new TokenUsage(usage.getPromptTokens(), usage.getCompletionTokens(), usage.getTotalTokens());
	}

	@PreDestroy
	void shutdown() {
		executor.shutdownNow();
	}

}
