package com.documind.model.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * Investigation input. {@code maxSubQuestions} and {@code topK} fall back to configured defaults when omitted.
 * {@code documentIds} optionally restricts the investigation to specific documents.
 */
public record InvestigationRequest(
		@NotBlank @Size(max = 2000) String question,
		@Min(1) @Max(10) Integer maxSubQuestions,
		@Min(1) @Max(20) Integer topK,
		@Size(max = 100) List<@NotBlank String> documentIds) {

	public InvestigationRequest {
		question = question == null ? null : question.strip();
		documentIds = documentIds == null ? List.of() : List.copyOf(documentIds);
	}

	public InvestigationRequest withDefaults(int defaultMaxSubQuestions, int defaultTopK) {
		return new InvestigationRequest(question, maxSubQuestions == null ? defaultMaxSubQuestions : maxSubQuestions,
				topK == null ? defaultTopK : topK, documentIds);
	}

}
