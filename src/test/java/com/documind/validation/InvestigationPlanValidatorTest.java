package com.documind.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import java.util.List;

import com.documind.agent.output.PlannerLlmOutput;
import com.documind.agent.output.PlannerLlmOutput.PlannedSubQuestion;
import com.documind.exception.AgentOutputValidationException;
import com.documind.exception.ErrorCode;
import com.documind.model.investigation.SubQuestion;
import org.junit.jupiter.api.Test;

class InvestigationPlanValidatorTest {

	private static final String QUESTION = "What are the technical and financial risks of the migration?";

	private final InvestigationPlanValidator validator = new InvestigationPlanValidator();

	@Test
	void removesBlankExactAndNearDuplicateSubQuestionsAndAssignsSequentialIds() {
		PlannerLlmOutput output = output(sq("What are the technical risks?"), sq("  "),
				sq("what are the TECHNICAL risks"), sq("Which technical risks are there?"),
				sq("What are the financial risks?"));

		InvestigationPlanValidator.ValidatedPlan validated = validator.validate(QUESTION, output, 5);

		assertThat(validated.plan().subQuestions()).extracting(SubQuestion::id).containsExactly("SQ1", "SQ2");
		assertThat(validated.plan().subQuestions()).extracting(SubQuestion::question)
			.containsExactly("What are the technical risks?", "What are the financial risks?");
		assertThat(validated.warnings()).contains("Dropped a blank sub-question")
			.filteredOn(w -> w.startsWith("Dropped duplicate sub-question"))
			.hasSize(2);
	}

	@Test
	void enforcesTheSubQuestionLimit() {
		PlannerLlmOutput output = output(sq("What does the migration cost?"), sq("Who operates the new services?"),
				sq("How long will the migration take?"));

		InvestigationPlanValidator.ValidatedPlan validated = validator.validate(QUESTION, output, 2);

		assertThat(validated.plan().subQuestions()).extracting(SubQuestion::question)
			.containsExactly("What does the migration cost?", "Who operates the new services?");
		assertThat(validated.warnings()).singleElement().asString().contains("beyond the limit of 2");
	}

	@Test
	void planWithoutUsableSubQuestionsIsRejectedAsRetryable() {
		assertThatThrownBy(() -> validator.validate(QUESTION, output(sq(" "), sq(null)), 5))
			.isInstanceOfSatisfying(AgentOutputValidationException.class, ex -> {
				assertThat(ex.retryable()).isTrue();
				assertThat(ex.errorCode()).isEqualTo(ErrorCode.AGENT_OUTPUT_INVALID);
			});
		assertThatThrownBy(() -> validator.validate(QUESTION, new PlannerLlmOutput(null, null, null), 5))
			.isInstanceOf(AgentOutputValidationException.class);
	}

	@Test
	void cleansKeywordsAndFallsBackToOriginalQuestionAsIntent() {
		List<String> keywords = new java.util.ArrayList<>(Arrays.asList("cost", " ", null, "cost", "budget"));
		for (int i = 0; i < 20; i++) {
			keywords.add("k" + i);
		}
		PlannerLlmOutput output = new PlannerLlmOutput("  ", List.of("Find costs", " "),
				List.of(new PlannedSubQuestion("What\n does it   cost?", "  ", keywords)));

		InvestigationPlanValidator.ValidatedPlan validated = validator.validate(QUESTION, output, 3);

		SubQuestion sq = validated.plan().subQuestions().getFirst();
		assertThat(sq.question()).isEqualTo("What does it cost?");
		assertThat(sq.expectedInformation()).isNull();
		assertThat(sq.keywords()).hasSize(InvestigationPlanValidator.MAX_KEYWORDS)
			.startsWith("cost", "budget", "k0")
			.doesNotHaveDuplicates();
		assertThat(validated.plan().intent()).isEqualTo(QUESTION);
		assertThat(validated.plan().objectives()).containsExactly("Find costs");
	}

	private static PlannedSubQuestion sq(String question) {
		return new PlannedSubQuestion(question, "details", List.of("keyword"));
	}

	private static PlannerLlmOutput output(PlannedSubQuestion... subQuestions) {
		return new PlannerLlmOutput("intent", List.of(), Arrays.asList(subQuestions));
	}

}
