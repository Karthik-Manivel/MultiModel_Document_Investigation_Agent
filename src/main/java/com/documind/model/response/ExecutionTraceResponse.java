package com.documind.model.response;

import com.documind.model.agent.AgentExecutionTrace;
import com.documind.model.investigation.Investigation;
import com.documind.model.investigation.InvestigationEvent;
import com.documind.model.investigation.InvestigationFailure;
import com.documind.model.investigation.InvestigationStatus;
import java.time.Instant;
import java.util.List;

public record ExecutionTraceResponse(String investigationId, String correlationId, InvestigationStatus status,
		Instant startedAt, Instant completedAt, long totalDurationMs, InvestigationFailure failure,
		List<AgentExecutionTrace> agents, List<InvestigationEvent> history) {

	public static ExecutionTraceResponse from(Investigation inv) {
		return new ExecutionTraceResponse(inv.investigationId(), inv.correlationId(), inv.status(), inv.startedAt(),
				inv.completedAt(), inv.durationMs(), inv.failure(), inv.traces(), inv.history());
	}

}
