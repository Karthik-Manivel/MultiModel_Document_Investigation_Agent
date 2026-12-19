package com.documind.orchestrator;

import static com.documind.TestFixtures.evidence;
import static com.documind.TestFixtures.plan;
import static com.documind.TestFixtures.research;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Set;

import com.documind.agent.AnalysisInput;
import com.documind.agent.EvidenceAnalystAgent;
import com.documind.agent.EvidenceResearcherAgent;
import com.documind.agent.InvestigationPlannerAgent;
import com.documind.agent.PlanningInput;
import com.documind.agent.ReportGeneratorAgent;
import com.documind.agent.ReportInput;
import com.documind.agent.ResearchInput;
import com.documind.config.AgentProperties;
import com.documind.config.InvestigationProperties;
import com.documind.exception.ErrorCode;
import com.documind.exception.LlmUnavailableException;
import com.documind.exception.NoDocumentsAvailableException;
import com.documind.model.agent.AgentExecutionStatus;
import com.documind.model.agent.AgentExecutionTrace;
import com.documind.model.agent.AgentName;
import com.documind.model.agent.AgentResult;
import com.documind.model.evidence.EvidenceAnalysis;
import com.documind.model.evidence.EvidenceAssessment;
import com.documind.model.evidence.ResearchResult;
import com.documind.model.investigation.Investigation;
import com.documind.model.investigation.InvestigationPlan;
import com.documind.model.investigation.InvestigationStatus;
import com.documind.model.report.InvestigationReport;
import com.documind.model.request.InvestigationRequest;
import com.documind.repository.InvestigationRepository;
import com.documind.util.SecretRedactor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.mock.env.MockEnvironment;

class InvestigationOrchestratorTest {

	private final InvestigationPlannerAgent planner = agent(InvestigationPlannerAgent.class,
			AgentName.INVESTIGATION_PLANNER);

	private final EvidenceResearcherAgent researcher = agent(EvidenceResearcherAgent.class,
			AgentName.EVIDENCE_RESEARCHER);

	private final EvidenceAnalystAgent analyst = agent(EvidenceAnalystAgent.class, AgentName.EVIDENCE_ANALYST);

	private final ReportGeneratorAgent reporter = agent(ReportGeneratorAgent.class, AgentName.REPORT_GENERATOR);

	private final InvestigationRepository repository = new InvestigationRepository(new InvestigationProperties(5, 10));

	private final InvestigationPlan plan = plan("What are the technical risks?");

	private final ResearchResult research = research(plan, evidence("E1", "SQ1", "doc-a", null, "Risky."));

	private final EvidenceAnalysis analysis = new EvidenceAnalysis(List.of(), List.of(), List.of(), List.of(),
			EvidenceAssessment.INSUFFICIENT, "none", List.of(), research);

	private final InvestigationReport report = new InvestigationReport(plan.originalQuestion(), "summary", "scope",
			List.of(), List.of(), "detail", List.of(), List.of(), "conclusion", EvidenceAssessment.INSUFFICIENT,
			List.of(), List.of(), "# md");

	private InvestigationOrchestrator orchestrator;

	@BeforeEach
	void setUp() {
		DefaultListableBeanFactory beans = new DefaultListableBeanFactory();
		SecretRedactor redactor = new SecretRedactor(new MockEnvironment());
		AgentExecutor executor = new AgentExecutor(new AgentProperties(1, Duration.ZERO, 2.0, Duration.ZERO),
				Clock.systemUTC(), redactor, beans.getBeanProvider(Sleeper.class));
		orchestrator = new InvestigationOrchestrator(planner, researcher, analyst, reporter, executor, repository,
				redactor, Clock.systemUTC());
	}

	@Test
	void runsAgentsInOrderHandingEachOutputToTheNextAgent() {
		when(planner.execute(any())).thenReturn(AgentResult.of(plan));
		when(researcher.execute(any())).thenReturn(AgentResult.of(research));
		when(analyst.execute(any())).thenReturn(AgentResult.of(analysis));
		when(reporter.execute(any())).thenReturn(AgentResult.of(report));

		Investigation investigation = orchestrator.investigate("inv-1", request());

		InOrder order = inOrder(planner, researcher, analyst, reporter);
		order.verify(planner).execute(new PlanningInput("What are the risks?", 3));
		order.verify(researcher).execute(new ResearchInput(plan, 4, Set.of("doc-a")));
		order.verify(analyst).execute(new AnalysisInput(plan, research));
		order.verify(reporter).execute(new ReportInput(plan, analysis));
		assertThat(investigation.status()).isEqualTo(InvestigationStatus.COMPLETED);
		assertThat(investigation.report()).isSameAs(report);
		assertThat(investigation.failure()).isNull();
		assertThat(investigation.traces()).extracting(AgentExecutionTrace::agent)
			.containsExactly(AgentName.INVESTIGATION_PLANNER, AgentName.EVIDENCE_RESEARCHER,
					AgentName.EVIDENCE_ANALYST, AgentName.REPORT_GENERATOR);
		assertThat(investigation.traces()).extracting(AgentExecutionTrace::status)
			.containsOnly(AgentExecutionStatus.SUCCESS);
		assertThat(investigation.history()).extracting(e -> e.message())
			.anyMatch(m -> m.startsWith("PLANNING"))
			.anyMatch(m -> m.startsWith("COMPLETED"));
		assertThat(repository.findById("inv-1")).contains(investigation);
	}

	@Test
	void plannerFailureMarksAllDownstreamAgentsSkipped() {
		when(planner.execute(any())).thenThrow(new LlmUnavailableException("No LLM is configured", false, null));

		Investigation investigation = orchestrator.investigate("inv-2", request());

		assertThat(investigation.status()).isEqualTo(InvestigationStatus.FAILED);
		assertThat(investigation.failure().failedAgent()).isEqualTo("Investigation Planner");
		assertThat(investigation.failure().errorCode()).isEqualTo(ErrorCode.LLM_UNAVAILABLE);
		assertThat(investigation.traces()).extracting(AgentExecutionTrace::agent, AgentExecutionTrace::status)
			.containsExactly(org.assertj.core.groups.Tuple.tuple(AgentName.INVESTIGATION_PLANNER,
					AgentExecutionStatus.FAILED),
					org.assertj.core.groups.Tuple.tuple(AgentName.EVIDENCE_RESEARCHER, AgentExecutionStatus.SKIPPED),
					org.assertj.core.groups.Tuple.tuple(AgentName.EVIDENCE_ANALYST, AgentExecutionStatus.SKIPPED),
					org.assertj.core.groups.Tuple.tuple(AgentName.REPORT_GENERATOR, AgentExecutionStatus.SKIPPED));
		assertThat(investigation.traces().get(1).outputSummary())
			.isEqualTo("Skipped because Investigation Planner failed");
		verify(researcher, never()).execute(any());
		verify(analyst, never()).execute(any());
		verify(reporter, never()).execute(any());
		assertThat(investigation.plan()).isNull();
	}

	@Test
	void researcherFailureKeepsThePlanAndSkipsLaterAgents() {
		when(planner.execute(any())).thenReturn(AgentResult.of(plan));
		when(researcher.execute(any())).thenThrow(new NoDocumentsAvailableException("nothing indexed"));

		Investigation investigation = orchestrator.investigate("inv-3", request());

		assertThat(investigation.status()).isEqualTo(InvestigationStatus.FAILED);
		assertThat(investigation.plan()).isEqualTo(plan);
		assertThat(investigation.failure().failedAgent()).isEqualTo("Evidence Researcher");
		assertThat(investigation.traces()).extracting(AgentExecutionTrace::status)
			.containsExactly(AgentExecutionStatus.SUCCESS, AgentExecutionStatus.FAILED, AgentExecutionStatus.SKIPPED,
					AgentExecutionStatus.SKIPPED);
		verify(analyst, never()).execute(any());
		verify(reporter, never()).execute(any());
	}

	@Test
	void reportFailureLeavesNoReportAndNothingSkipped() {
		when(planner.execute(any())).thenReturn(AgentResult.of(plan));
		when(researcher.execute(any())).thenReturn(AgentResult.of(research));
		when(analyst.execute(any())).thenReturn(AgentResult.of(analysis));
		when(reporter.execute(any())).thenThrow(new IllegalStateException("renderer crashed"));

		Investigation investigation = orchestrator.investigate("inv-4", request());

		assertThat(investigation.status()).isEqualTo(InvestigationStatus.FAILED);
		assertThat(investigation.report()).isNull();
		assertThat(investigation.analysis()).isEqualTo(analysis);
		assertThat(investigation.failure().failedAgent()).isEqualTo("Report Generator");
		assertThat(investigation.failure().errorCode()).isEqualTo(ErrorCode.INTERNAL_ERROR);
		assertThat(investigation.traces()).extracting(AgentExecutionTrace::status)
			.containsExactly(AgentExecutionStatus.SUCCESS, AgentExecutionStatus.SUCCESS, AgentExecutionStatus.SUCCESS,
					AgentExecutionStatus.FAILED);
	}

	private static InvestigationRequest request() {
		return new InvestigationRequest("What are the risks?", 3, 4, List.of("doc-a"));
	}

	private static <T extends com.documind.agent.Agent<?, ?>> T agent(Class<T> type, AgentName name) {
		T agent = mock(type);
		when(agent.name()).thenReturn(name);
		return agent;
	}

}
