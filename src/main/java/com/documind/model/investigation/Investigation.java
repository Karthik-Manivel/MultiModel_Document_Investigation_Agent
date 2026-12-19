package com.documind.model.investigation;

import com.documind.model.agent.AgentExecutionTrace;
import com.documind.model.evidence.EvidenceAnalysis;
import com.documind.model.evidence.ResearchResult;
import com.documind.model.report.InvestigationReport;
import com.documind.model.request.InvestigationRequest;
import java.time.Instant;
import java.util.List;

/**
 * Immutable snapshot of an investigation, taken when the orchestrator finishes (successfully or not).
 */
public record Investigation(String investigationId, String correlationId, InvestigationRequest request,
		InvestigationStatus status, Instant startedAt, Instant completedAt, long durationMs, InvestigationPlan plan,
		ResearchResult research, EvidenceAnalysis analysis, InvestigationReport report, InvestigationFailure failure,
		List<AgentExecutionTrace> traces, List<InvestigationEvent> history) {

	public Investigation {
		traces = List.copyOf(traces);
		history = List.copyOf(history);
	}

}
