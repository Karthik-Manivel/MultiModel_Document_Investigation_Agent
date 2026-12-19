package com.documind.agent.output;

import jakarta.validation.constraints.NotBlank;

/** Narrative sections written by the LLM; structured sections of the report are built deterministically. */
public record ReportLlmOutput(
		@NotBlank String executiveSummary,
		String investigationScope,
		@NotBlank String detailedAnalysis,
		@NotBlank String conclusion) {
}
