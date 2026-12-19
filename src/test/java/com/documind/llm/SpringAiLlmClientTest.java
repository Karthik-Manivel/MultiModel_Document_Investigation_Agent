package com.documind.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.List;

import com.documind.agent.output.ReportLlmOutput;
import com.documind.config.LlmProperties;
import com.documind.exception.ErrorCode;
import com.documind.exception.LlmResponseFormatException;
import com.documind.exception.LlmTimeoutException;
import com.documind.exception.LlmUnavailableException;
import com.documind.util.SecretRedactor;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.retry.TransientAiException;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.mock.env.MockEnvironment;

class SpringAiLlmClientTest {

	private static final LlmRequest REQUEST = new LlmRequest("report-generation", "system rules", "user data");

	private final ValidatorFactory validators = Validation.buildDefaultValidatorFactory();

	private final ChatModel chatModel = mock(ChatModel.class);

	private SpringAiLlmClient client;

	@AfterEach
	void tearDown() {
		if (client != null) {
			client.shutdown();
		}
		validators.close();
	}

	@Test
	void missingChatModelIsAPermanentLlmUnavailableError() {
		client = client(null, Duration.ofSeconds(5));

		assertThatThrownBy(() -> client.generate(REQUEST, ReportLlmOutput.class))
			.isInstanceOfSatisfying(LlmUnavailableException.class, ex -> {
				assertThat(ex.retryable()).isFalse();
				assertThat(ex.getMessage()).contains("LLM_PROVIDER=none");
			});
	}

	@Test
	void sendsSystemAndUserMessagesAndParsesTheResponse() {
		when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
			Prompt prompt = invocation.getArgument(0);
			assertThat(prompt.getInstructions()).extracting(Message::getMessageType, Message::getText)
				.containsExactly(org.assertj.core.groups.Tuple.tuple(MessageType.SYSTEM, "system rules"),
						org.assertj.core.groups.Tuple.tuple(MessageType.USER, "user data"));
			return response("""
					{"executiveSummary": "S [E1]", "detailedAnalysis": "D", "conclusion": "C"}""");
		});
		client = client(chatModel, Duration.ofSeconds(5));

		LlmResponse<ReportLlmOutput> response = client.generate(REQUEST, ReportLlmOutput.class);

		assertThat(response.content().executiveSummary()).isEqualTo("S [E1]");
		assertThat(response.rawText()).contains("\"conclusion\": \"C\"");
	}

	@Test
	void slowModelCallsTimeOutAsRetryableErrors() {
		when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
			Thread.sleep(5_000);
			return response("{}");
		});
		client = client(chatModel, Duration.ofMillis(100));

		long start = System.nanoTime();
		assertThatThrownBy(() -> client.generate(REQUEST, ReportLlmOutput.class))
			.isInstanceOfSatisfying(LlmTimeoutException.class, ex -> {
				assertThat(ex.retryable()).isTrue();
				assertThat(ex.errorCode()).isEqualTo(ErrorCode.LLM_TIMEOUT);
			});
		assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(3));
	}

	@Test
	void providerErrorsAreClassified() {
		when(chatModel.call(any(Prompt.class))).thenThrow(new TransientAiException("503 overloaded"));
		client = client(chatModel, Duration.ofSeconds(5));

		assertThatThrownBy(() -> client.generate(REQUEST, ReportLlmOutput.class))
			.isInstanceOfSatisfying(LlmUnavailableException.class, ex -> assertThat(ex.retryable()).isTrue());
	}

	@Test
	void emptyModelOutputIsARetryableFormatError() {
		when(chatModel.call(any(Prompt.class))).thenReturn(response(null));
		client = client(chatModel, Duration.ofSeconds(5));

		assertThatThrownBy(() -> client.generate(REQUEST, ReportLlmOutput.class))
			.isInstanceOfSatisfying(LlmResponseFormatException.class, ex -> assertThat(ex.retryable()).isTrue());
	}

	private SpringAiLlmClient client(ChatModel model, Duration timeout) {
		DefaultListableBeanFactory beans = new DefaultListableBeanFactory();
		if (model != null) {
			beans.registerSingleton("chatModel", model);
		}
		SecretRedactor redactor = new SecretRedactor(new MockEnvironment());
		return new SpringAiLlmClient(beans.getBeanProvider(ChatModel.class),
				new StructuredOutputParser(validators.getValidator()), new LlmErrorClassifier(redactor),
				new LlmProperties(model == null ? "none" : "openai", timeout, 1500));
	}

	private static ChatResponse response(String text) {
		return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
	}

}
