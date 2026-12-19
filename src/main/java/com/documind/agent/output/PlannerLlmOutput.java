package com.documind.agent.output;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

/** Raw planner output as returned by the LLM (before business validation). */
public record PlannerLlmOutput(
		String intent,
		List<String> objectives,
		@NotEmpty(message = "must contain at least one sub-question") @Size(max = 25) List<@Valid PlannedSubQuestion> subQuestions) {

	public record PlannedSubQuestion(
			@NotBlank String question,
			String expectedInformation,
			List<String> keywords) {
	}

}
