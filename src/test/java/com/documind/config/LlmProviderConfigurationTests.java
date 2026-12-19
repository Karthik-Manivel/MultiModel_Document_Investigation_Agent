package com.documind.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.documind.DocuMindApplication;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * Verifies that the LLM_PROVIDER / LLM_MODEL / LLM_API_KEY environment variables select and configure
 * the Spring AI chat model. Command-line arguments are used because they take precedence over both
 * OS environment variables and a developer's local .env file. No network calls are made.
 */
class LlmProviderConfigurationTests {

	private static final String FAKE_KEY = "test-key-not-real";

	@ParameterizedTest
	@CsvSource({
			"google-genai, gemini-test-model, org.springframework.ai.google.genai.GoogleGenAiChatModel, spring.ai.google.genai.api-key",
			"openai,       gpt-test-model,    org.springframework.ai.openai.OpenAiChatModel,             spring.ai.openai.api-key" })
	void llmEnvironmentVariablesSelectAndConfigureChatModel(String provider, String model, String expectedChatModel,
			String apiKeyProperty) {
		try (ConfigurableApplicationContext context = start("--LLM_PROVIDER=" + provider, "--LLM_MODEL=" + model,
				"--LLM_API_KEY=" + FAKE_KEY)) {

			ChatModel chatModel = context.getBean(ChatModel.class);

			assertThat(chatModel.getClass().getName()).isEqualTo(expectedChatModel);
			assertThat(chatModel.getDefaultOptions().getModel()).isEqualTo(model);
			assertThat(context.getEnvironment().getProperty(apiKeyProperty)).isEqualTo(FAKE_KEY);
		}
	}

	@Test
	void unknownProviderFailsStartupInsteadOfRunningWithoutChatModel() {
		assertThatThrownBy(() -> start("--LLM_PROVIDER=gemini", "--LLM_API_KEY=" + FAKE_KEY).close())
			.hasStackTraceContaining("documind.llm")
			.hasStackTraceContaining("must be one of: google-genai (Gemini), openai, none");
	}

	private static ConfigurableApplicationContext start(String... args) {
		return new SpringApplicationBuilder(DocuMindApplication.class).web(WebApplicationType.NONE)
			.profiles("test")
			.run(args);
	}

}
