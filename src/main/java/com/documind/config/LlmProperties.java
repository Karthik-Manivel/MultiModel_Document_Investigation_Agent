package com.documind.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * LLM settings bound from the {@code LLM_*} environment variables (see application.yml).
 * The provider is validated at startup because Spring AI silently creates no chat model
 * for an unknown {@code spring.ai.model.chat} value.
 *
 * @param provider selected Spring AI chat model provider
 * @param timeout maximum time for a single LLM call before it is abandoned and treated as a transient failure
 * @param maxEvidenceCharsPerItem passage length sent to the LLM per evidence item (citations always keep full text)
 */
@Validated
@ConfigurationProperties(prefix = "documind.llm")
public record LlmProperties(
		@NotBlank
		@Pattern(regexp = "google-genai|openai|none",
				message = "must be one of: google-genai (Gemini), openai, none - set the LLM_PROVIDER environment variable")
		String provider,
		@NotNull @DefaultValue("90s") Duration timeout,
		@Min(200) @Max(20000) @DefaultValue("1500") int maxEvidenceCharsPerItem) {
}
