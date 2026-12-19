package com.documind.config;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Retry policy applied by the orchestrator to every agent. Only retryable failures (timeouts, rate limits,
 * malformed or invalid LLM output) are retried; permanent errors fail immediately.
 */
@Validated
@ConfigurationProperties(prefix = "documind.agent")
public record AgentProperties(
		@Min(1) @Max(10) @DefaultValue("3") int maxAttempts,
		@NotNull @DefaultValue("1s") Duration initialBackoff,
		@DecimalMin("1.0") @DefaultValue("2.0") double backoffMultiplier,
		@NotNull @DefaultValue("15s") Duration maxBackoff) {

	public Duration backoffForRetry(int retryNumber) {
		double millis = initialBackoff.toMillis() * Math.pow(backoffMultiplier, Math.max(0, retryNumber - 1));
		return Duration.ofMillis((long) Math.min(millis, maxBackoff.toMillis()));
	}

}
