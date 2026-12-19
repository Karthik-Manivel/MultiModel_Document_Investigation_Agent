package com.documind.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * @param defaultMaxSubQuestions used when a request omits {@code maxSubQuestions}
 * @param historyLimit number of finished investigations kept in memory
 */
@Validated
@ConfigurationProperties(prefix = "documind.investigation")
public record InvestigationProperties(
		@Min(1) @Max(10) @DefaultValue("5") int defaultMaxSubQuestions,
		@Min(1) @Max(10000) @DefaultValue("200") int historyLimit) {
}
