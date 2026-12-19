package com.documind.config;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Chunking and BM25 retrieval settings. {@code minRelevance} is applied to the relevance score (0..1), i.e. the
 * weighted share of query terms found in a passage.
 */
@Validated
@ConfigurationProperties(prefix = "documind.retrieval")
public record RetrievalProperties(
		@Min(200) @Max(10000) @DefaultValue("1000") int chunkSize,
		@Min(0) @Max(5000) @DefaultValue("150") int chunkOverlap,
		@Min(1) @Max(20) @DefaultValue("5") int defaultTopK,
		@DecimalMin("0.0") @DecimalMax("1.0") @DefaultValue("0.25") double minRelevance,
		@DecimalMin("0.0") @DefaultValue("1.2") double bm25K1,
		@DecimalMin("0.0") @DecimalMax("1.0") @DefaultValue("0.75") double bm25B) {

	public RetrievalProperties {
		if (chunkOverlap >= chunkSize) {
			throw new IllegalArgumentException("documind.retrieval.chunk-overlap (" + chunkOverlap
					+ ") must be smaller than documind.retrieval.chunk-size (" + chunkSize + ")");
		}
	}

}
