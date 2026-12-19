package com.documind.orchestrator;

import java.time.Clock;
import java.util.List;

import com.documind.agent.AnalysisInput;
import com.documind.agent.EvidenceAnalystAgent;
import com.documind.agent.EvidenceResearcherAgent;
import com.documind.agent.InvestigationPlannerAgent;
import com.documind.agent.PlanningInput;
import com.documind.agent.ReportGeneratorAgent;
import com.documind.agent.ReportInput;
import com.documind.agent.ResearchInput;
import com.documind.exception.AgentExecutionException;
import com.documind.exception.ErrorCode;
import com.documind.model.agent.AgentExecutionTrace;
import com.documind.model.agent.AgentName;
import com.documind.model.evidence.EvidenceAnalysis;
import com.documind.model.evidence.EvidenceStatus;
import com.documind.model.evidence.ResearchResult;
import com.documind.model.investigation.Investigation;
import com.documind.model.investigation.InvestigationContext;
import com.documind.model.investigation.InvestigationFailure;
import com.documind.model.investigation.InvestigationPlan;
import com.documind.model.investigation.InvestigationStatus;
import com.documind.model.report.InvestigationReport;
import com.documind.model.request.InvestigationRequest;
import com.documind.repository.InvestigationRepository;
import com.documind.trace.CorrelationIdFilter;
import com.documind.util.SecretRedactor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import org.springframework.stereotype.Component;

/**
 * Coordinates the four agents sequentially: Planner → Researcher → Analyst → Report Generator. It owns the shared
 * {@link InvestigationContext}, hands typed outputs from one agent to the next, records the execution trace and stops
 * the pipeline when an agent fails (dependent agents are marked SKIPPED). The orchestrator contains no agent logic.
 */
@Component
public class InvestigationOrchestrator {

	private static final Logger log = LoggerFactory.getLogger(InvestigationOrchestrator.class);

	private static final List<AgentName> PIPELINE = List.of(AgentName.INVESTIGATION_PLANNER,
			AgentName.EVIDENCE_RESEARCHER, AgentName.EVIDENCE_ANALYST, AgentName.REPORT_GENERATOR);

	private final InvestigationPlannerAgent planner;

	private final EvidenceResearcherAgent researcher;

	private final EvidenceAnalystAgent analyst;

	private final ReportGeneratorAgent reporter;

	private final AgentExecutor executor;

	private final InvestigationRepository repository;

	private final SecretRedactor redactor;

	private final Clock clock;

	public InvestigationOrchestrator(InvestigationPlannerAgent planner, EvidenceResearcherAgent researcher,
			EvidenceAnalystAgent analyst, ReportGeneratorAgent reporter, AgentExecutor executor,
			InvestigationRepository repository, SecretRedactor redactor, Clock clock) {
		this.planner = planner;
		this.researcher = researcher;
		this.analyst = analyst;
		this.reporter = reporter;
		this.executor = executor;
		this.repository = repository;
		this.redactor = redactor;
		this.clock = clock;
	}

	/**
	 * Runs the investigation and stores its snapshot. {@code request} must already have defaults applied.
	 * @return the final snapshot, with status COMPLETED or FAILED
	 */
	public Investigation investigate(String investigationId, InvestigationRequest request) {
		InvestigationContext context = new InvestigationContext(investigationId, MDC.get(CorrelationIdFilter.MDC_KEY),
				request, clock.instant());
		MDC.put("investigationId", investigationId);
		try {
			log.info("Investigation {} started: maxSubQuestions={}, topK={}, documents={}", investigationId,
					request.maxSubQuestions(), request.topK(),
					request.documentIds().isEmpty() ? "all" : request.documentIds());
			context.record(clock.instant(), "Investigation created");
			run(context);
		}
		catch (RuntimeException ex) {
			log.error("Investigation {} failed unexpectedly", investigationId, ex);
			context.fail(new InvestigationFailure(null, ErrorCode.INTERNAL_ERROR,
					"Unexpected orchestration error: " + redactor.redact(String.valueOf(ex.getMessage()))),
					clock.instant());
		}
		finally {
			Investigation snapshot = context.snapshot(clock.instant());
			repository.save(snapshot);
			log.info("Investigation {} finished with status {} in {} ms", investigationId, snapshot.status(),
					snapshot.durationMs());
			MDC.remove("investigationId");
		}
		return repository.findById(investigationId).orElseThrow();
	}

	private void run(InvestigationContext context) {
		InvestigationRequest request = context.request();

		context.transition(InvestigationStatus.PLANNING, clock.instant(), "decomposing the question");
		AgentOutcome<InvestigationPlan> planned = executor.execute(planner,
				new PlanningInput(request.question(), request.maxSubQuestions()));
		if (!handoff(context, planned)) {
			return;
		}
		context.plan(planned.output());
		context.record(clock.instant(), "Plan created with " + planned.output().subQuestions().size()
				+ " sub-questions");

		context.transition(InvestigationStatus.RESEARCHING, clock.instant(), "retrieving evidence");
		AgentOutcome<ResearchResult> researched = executor.execute(researcher,
				new ResearchInput(context.plan(), request.topK(), java.util.Set.copyOf(request.documentIds())));
		if (!handoff(context, researched)) {
			return;
		}
		context.research(researched.output());
		long missing = researched.output()
			.subQuestionResults()
			.stream()
			.filter(r -> r.status() == EvidenceStatus.NO_EVIDENCE)
			.count();
		context.record(clock.instant(), "Retrieved " + researched.output().evidence().size()
				+ " evidence passages; sub-questions without evidence: " + missing);

		context.transition(InvestigationStatus.ANALYZING, clock.instant(), "analyzing evidence");
		AgentOutcome<EvidenceAnalysis> analyzed = executor.execute(analyst,
				new AnalysisInput(context.plan(), context.research()));
		if (!handoff(context, analyzed)) {
			return;
		}
		context.analysis(analyzed.output());
		context.record(clock.instant(), "Evidence assessed as " + analyzed.output().overallEvidenceAssessment() + " ("
				+ analyzed.output().conflicts().size() + " conflicts, " + analyzed.output().evidenceGaps().size()
				+ " gaps)");

		context.transition(InvestigationStatus.REPORTING, clock.instant(), "generating report");
		AgentOutcome<InvestigationReport> reported = executor.execute(reporter,
				new ReportInput(context.plan(), context.analysis()));
		if (!handoff(context, reported)) {
			return;
		}
		context.report(reported.output());
		context.transition(InvestigationStatus.COMPLETED, clock.instant(),
				"report generated with " + reported.output().sources().size() + " cited sources");
	}

	/** Records the agent trace; on failure marks the investigation FAILED and the remaining agents SKIPPED. */
	private boolean handoff(InvestigationContext context, AgentOutcome<?> outcome) {
		context.addTrace(outcome.trace());
		if (outcome.succeeded()) {
			return true;
		}
		AgentExecutionException failure = outcome.failure();
		AgentName failed = failure.agent();
		context.fail(new InvestigationFailure(failed.displayName(), failure.errorCode(), failure.getMessage()),
				clock.instant());
		PIPELINE.stream()
			.skip(PIPELINE.indexOf(failed) + 1L)
			.forEach(next -> context.addTrace(
					AgentExecutionTrace.skipped(next, "Skipped because " + failed.displayName() + " failed")));
		return false;
	}

}
