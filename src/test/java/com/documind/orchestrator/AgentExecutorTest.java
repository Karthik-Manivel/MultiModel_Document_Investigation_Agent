package com.documind.orchestrator;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.Supplier;

import com.documind.agent.Agent;
import com.documind.config.AgentProperties;
import com.documind.exception.DocuMindException;
import com.documind.exception.ErrorCode;
import com.documind.exception.InvalidRequestException;
import com.documind.exception.LlmTimeoutException;
import com.documind.model.agent.AgentExecutionStatus;
import com.documind.model.agent.AgentName;
import com.documind.model.agent.AgentResult;
import com.documind.model.agent.AttemptFailure;
import com.documind.util.SecretRedactor;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.mock.env.MockEnvironment;

class AgentExecutorTest {

	private final List<Duration> sleeps = new ArrayList<>();

	private final AgentExecutor executor = executor(3);

	@Test
	void retriesRetryableFailuresWithBackoffUntilSuccess() {
		ScriptedAgent agent = new ScriptedAgent(() -> {
			throw new LlmTimeoutException("timed out");
		}, () -> {
			throw new LlmTimeoutException("timed out again");
		}, () -> AgentResult.of("done"));

		AgentOutcome<String> outcome = executor.execute(agent, "input");

		assertThat(outcome.succeeded()).isTrue();
		assertThat(outcome.output()).isEqualTo("done");
		assertThat(outcome.trace().status()).isEqualTo(AgentExecutionStatus.SUCCESS);
		assertThat(outcome.trace().attempts()).isEqualTo(3);
		assertThat(outcome.trace().retryCount()).isEqualTo(2);
		assertThat(outcome.trace().failedAttempts()).extracting(AttemptFailure::attempt, AttemptFailure::errorCode)
			.containsExactly(org.assertj.core.groups.Tuple.tuple(1, ErrorCode.LLM_TIMEOUT),
					org.assertj.core.groups.Tuple.tuple(2, ErrorCode.LLM_TIMEOUT));
		assertThat(sleeps).containsExactly(Duration.ofMillis(100), Duration.ofMillis(200));
		assertThat(agent.calls).isEqualTo(3);
	}

	@Test
	void permanentFailuresAreNotRetried() {
		ScriptedAgent agent = new ScriptedAgent(() -> {
			throw new InvalidRequestException("bad input");
		}, () -> AgentResult.of("never reached"));

		AgentOutcome<String> outcome = executor.execute(agent, "input");

		assertThat(outcome.succeeded()).isFalse();
		assertThat(agent.calls).isEqualTo(1);
		assertThat(sleeps).isEmpty();
		assertThat(outcome.trace().status()).isEqualTo(AgentExecutionStatus.FAILED);
		assertThat(outcome.trace().attempts()).isEqualTo(1);
		assertThat(outcome.trace().errorCode()).isEqualTo(ErrorCode.INVALID_REQUEST);
		assertThat(outcome.failure().agent()).isEqualTo(AgentName.EVIDENCE_ANALYST);
		assertThat(outcome.failure().getMessage()).isEqualTo("Evidence Analyst failed: bad input");
	}

	@Test
	void exhaustedRetriesFailWithEveryAttemptRecorded() {
		Supplier<AgentResult<String>> timeout = () -> {
			throw new LlmTimeoutException("timed out");
		};
		ScriptedAgent agent = new ScriptedAgent(timeout, timeout, timeout, timeout);

		AgentOutcome<String> outcome = executor.execute(agent, "input");

		assertThat(agent.calls).isEqualTo(3);
		assertThat(outcome.output()).isNull();
		assertThat(outcome.trace().status()).isEqualTo(AgentExecutionStatus.FAILED);
		assertThat(outcome.trace().attempts()).isEqualTo(3);
		assertThat(outcome.trace().retryCount()).isEqualTo(2);
		assertThat(outcome.trace().failedAttempts()).hasSize(3).allMatch(AttemptFailure::retryable);
		assertThat(outcome.trace().errorCode()).isEqualTo(ErrorCode.LLM_TIMEOUT);
		assertThat(outcome.failure().errorCode()).isEqualTo(ErrorCode.LLM_TIMEOUT);
		assertThat(outcome.failure().retryable()).isFalse();
		assertThat(sleeps).hasSize(2);
	}

	@Test
	void unexpectedExceptionsAndMissingOutputAreNotRetried() {
		ScriptedAgent crashing = new ScriptedAgent(() -> {
			throw new IllegalStateException("boom");
		});
		AgentOutcome<String> crashed = executor.execute(crashing, "input");
		assertThat(crashed.trace().errorCode()).isEqualTo(ErrorCode.INTERNAL_ERROR);
		assertThat(crashed.trace().errorMessage()).contains("IllegalStateException").contains("boom");
		assertThat(crashing.calls).isEqualTo(1);

		ScriptedAgent empty = new ScriptedAgent(() -> AgentResult.of(null));
		AgentOutcome<String> noOutput = executor.execute(empty, "input");
		assertThat(noOutput.trace().errorCode()).isEqualTo(ErrorCode.AGENT_OUTPUT_INVALID);
		assertThat(empty.calls).isEqualTo(1);
	}

	@Test
	void secretsAreRedactedFromTraceMessages() {
		ScriptedAgent agent = new ScriptedAgent(() -> {
			throw new DocuMindException(ErrorCode.LLM_UNAVAILABLE, "rejected key sk-abcdefghijklmnopqrstuvwx");
		});

		AgentOutcome<String> outcome = executor.execute(agent, "input");

		assertThat(outcome.trace().errorMessage()).doesNotContain("sk-abcdef").contains("[REDACTED]");
		assertThat(outcome.trace().failedAttempts().getFirst().message()).doesNotContain("sk-abcdef");
		assertThat(outcome.failure().getMessage()).doesNotContain("sk-abcdef");
	}

	@Test
	void singleAttemptPolicyNeverRetries() {
		Supplier<AgentResult<String>> timeout = () -> {
			throw new LlmTimeoutException("timed out");
		};
		ScriptedAgent agent = new ScriptedAgent(timeout, () -> AgentResult.of("late"));

		AgentOutcome<String> outcome = executor(1).execute(agent, "input");

		assertThat(outcome.succeeded()).isFalse();
		assertThat(agent.calls).isEqualTo(1);
	}

	private AgentExecutor executor(int maxAttempts) {
		DefaultListableBeanFactory beans = new DefaultListableBeanFactory();
		beans.registerSingleton("sleeper", (Sleeper) sleeps::add);
		return new AgentExecutor(new AgentProperties(maxAttempts, Duration.ofMillis(100), 2.0, Duration.ofSeconds(1)),
				Clock.systemUTC(), new SecretRedactor(new MockEnvironment()), beans.getBeanProvider(Sleeper.class));
	}

	private static final class ScriptedAgent implements Agent<String, String> {

		private final Deque<Supplier<AgentResult<String>>> script;

		int calls;

		@SafeVarargs
		ScriptedAgent(Supplier<AgentResult<String>>... steps) {
			this.script = new ArrayDeque<>(List.of(steps));
		}

		@Override
		public AgentName name() {
			return AgentName.EVIDENCE_ANALYST;
		}

		@Override
		public AgentResult<String> execute(String input) {
			calls++;
			return script.removeFirst().get();
		}

		@Override
		public String describeInput(String input) {
			return input;
		}

		@Override
		public String describeOutput(String output) {
			return output;
		}

	}

}
