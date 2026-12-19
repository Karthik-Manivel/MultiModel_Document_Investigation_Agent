package com.documind.agent;

import java.util.List;
import java.util.Map;

import com.documind.agent.output.AnalystLlmOutput;
import com.documind.config.LlmProperties;
import com.documind.llm.LlmClient;
import com.documind.llm.LlmRequest;
import com.documind.llm.LlmResponse;
import com.documind.llm.PromptTemplateFactory;
import com.documind.model.agent.AgentName;
import com.documind.model.agent.AgentResult;
import com.documind.model.evidence.EvidenceAnalysis;
import com.documind.validation.EvidenceAnalysisValidator;

import org.springframework.stereotype.Component;

/**
 * Agent 3 - determines which findings the evidence supports, detects conflicts and gaps (LLM), then validates every
 * evidence reference. When retrieval found nothing, the LLM is not called: the result is deterministically
 * INSUFFICIENT.
 */
@Component
public class EvidenceAnalystAgent implements Agent<AnalysisInput, EvidenceAnalysis> {

	private final LlmClient llmClient;

	private final PromptTemplateFactory prompts;

	private final EvidenceAnalysisValidator validator;

	private final LlmProperties llmProperties;

	public EvidenceAnalystAgent(LlmClient llmClient, PromptTemplateFactory prompts,
			EvidenceAnalysisValidator validator, LlmProperties llmProperties) {
		this.llmClient = llmClient;
		this.prompts = prompts;
		this.validator = validator;
		this.llmProperties = llmProperties;
	}

	@Override
	public AgentName name() {
		return AgentName.EVIDENCE_ANALYST;
	}

	@Override
	public AgentResult<EvidenceAnalysis> execute(AnalysisInput input) {
		if (!input.research().hasEvidence()) {
			return new AgentResult<>(validator.noEvidence(input.plan(), input.research()), null,
					List.of("No evidence was retrieved; LLM analysis skipped and evidence assessed as INSUFFICIENT"));
		}
		Map<String, Object> variables = Map.of("question", input.plan().originalQuestion(), "subQuestions",
				EvidencePromptFormatter.subQuestions(input.plan(), input.research()), "evidence",
				EvidencePromptFormatter.evidence(input.research().evidence(), llmProperties.maxEvidenceCharsPerItem()));
		LlmRequest request = new LlmRequest("evidence-analysis", prompts.render("analyst-system", variables),
				prompts.render("analyst-user", variables));
		LlmResponse<AnalystLlmOutput> response = llmClient.generate(request, AnalystLlmOutput.class);
		EvidenceAnalysis analysis = validator.validate(input.plan(), input.research(), response.content());
		return new AgentResult<>(analysis, response.usage(), analysis.validationWarnings());
	}

	@Override
	public String describeInput(AnalysisInput input) {
		return "%d sub-questions, %d evidence items".formatted(input.plan().subQuestions().size(),
				input.research().evidence().size());
	}

	@Override
	public String describeOutput(EvidenceAnalysis analysis) {
		return "%s: %d findings, %d conflicts, %d gaps, %d unanswered".formatted(
				analysis.overallEvidenceAssessment(), analysis.supportedFindings().size(), analysis.conflicts().size(),
				analysis.evidenceGaps().size(), analysis.unansweredQuestions().size());
	}

}
