package com.documind.agent;

import java.util.Map;

import com.documind.agent.output.PlannerLlmOutput;
import com.documind.llm.LlmClient;
import com.documind.llm.LlmRequest;
import com.documind.llm.LlmResponse;
import com.documind.llm.PromptTemplateFactory;
import com.documind.model.agent.AgentName;
import com.documind.model.agent.AgentResult;
import com.documind.model.investigation.InvestigationPlan;
import com.documind.util.TextUtils;
import com.documind.validation.InvestigationPlanValidator;

import org.springframework.stereotype.Component;

/**
 * Agent 1 - decomposes the investigation question into focused sub-questions (LLM) and validates the plan.
 */
@Component
public class InvestigationPlannerAgent implements Agent<PlanningInput, InvestigationPlan> {

	private final LlmClient llmClient;

	private final PromptTemplateFactory prompts;

	private final InvestigationPlanValidator validator;

	public InvestigationPlannerAgent(LlmClient llmClient, PromptTemplateFactory prompts,
			InvestigationPlanValidator validator) {
		this.llmClient = llmClient;
		this.prompts = prompts;
		this.validator = validator;
	}

	@Override
	public AgentName name() {
		return AgentName.INVESTIGATION_PLANNER;
	}

	@Override
	public AgentResult<InvestigationPlan> execute(PlanningInput input) {
		Map<String, Object> variables = Map.of("question", input.question(), "maxSubQuestions",
				input.maxSubQuestions());
		LlmRequest request = new LlmRequest("investigation-planning", prompts.render("planner-system", variables),
				prompts.render("planner-user", variables));
		LlmResponse<PlannerLlmOutput> response = llmClient.generate(request, PlannerLlmOutput.class);
		InvestigationPlanValidator.ValidatedPlan validated = validator.validate(input.question(), response.content(),
				input.maxSubQuestions());
		return new AgentResult<>(validated.plan(), response.usage(), validated.warnings());
	}

	@Override
	public String describeInput(PlanningInput input) {
		return "question=\"%s\", maxSubQuestions=%d".formatted(TextUtils.truncate(input.question(), 200),
				input.maxSubQuestions());
	}

	@Override
	public String describeOutput(InvestigationPlan plan) {
		return plan.subQuestions().size() + " sub-questions: " + String.join(" | ",
				plan.subQuestions().stream().map(sq -> sq.id() + " " + TextUtils.truncate(sq.question(), 80)).toList());
	}

}
