package com.documind.model.investigation;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import com.documind.model.agent.AgentExecutionTrace;
import com.documind.model.evidence.EvidenceAnalysis;
import com.documind.model.evidence.ResearchResult;
import com.documind.model.report.InvestigationReport;
import com.documind.model.request.InvestigationRequest;

/**
 * Shared, mutable state of one running investigation. Owned by the orchestrator (single thread); agents never see
 * it - they receive typed inputs built from it. {@link #snapshot(Instant)} produces the immutable
 * {@link Investigation} exposed through the API.
 */
public final class InvestigationContext {

	private final String investigationId;

	private final String correlationId;

	private final InvestigationRequest request;

	private final Instant startedAt;

	private final List<AgentExecutionTrace> traces = new ArrayList<>();

	private final List<InvestigationEvent> history = new ArrayList<>();

	private InvestigationStatus status = InvestigationStatus.CREATED;

	private InvestigationPlan plan;

	private ResearchResult research;

	private EvidenceAnalysis analysis;

	private InvestigationReport report;

	private InvestigationFailure failure;

	public InvestigationContext(String investigationId, String correlationId, InvestigationRequest request,
			Instant startedAt) {
		this.investigationId = investigationId;
		this.correlationId = correlationId;
		this.request = request;
		this.startedAt = startedAt;
	}

	public void transition(InvestigationStatus next, Instant at, String message) {
		this.status = next;
		history.add(new InvestigationEvent(at, next + ": " + message));
	}

	public void record(Instant at, String message) {
		history.add(new InvestigationEvent(at, message));
	}

	public void addTrace(AgentExecutionTrace trace) {
		traces.add(trace);
	}

	public void fail(InvestigationFailure failure, Instant at) {
		this.failure = failure;
		transition(InvestigationStatus.FAILED, at, failure.message());
	}

	public Investigation snapshot(Instant completedAt) {
		return new Investigation(investigationId, correlationId, request, status, startedAt, completedAt,
				Duration.between(startedAt, completedAt).toMillis(), plan, research, analysis, report, failure, traces,
				history);
	}

	public String investigationId() {
		return investigationId;
	}

	public InvestigationRequest request() {
		return request;
	}

	public InvestigationStatus status() {
		return status;
	}

	public InvestigationPlan plan() {
		return plan;
	}

	public void plan(InvestigationPlan plan) {
		this.plan = plan;
	}

	public ResearchResult research() {
		return research;
	}

	public void research(ResearchResult research) {
		this.research = research;
	}

	public EvidenceAnalysis analysis() {
		return analysis;
	}

	public void analysis(EvidenceAnalysis analysis) {
		this.analysis = analysis;
	}

	public InvestigationReport report() {
		return report;
	}

	public void report(InvestigationReport report) {
		this.report = report;
	}

}
