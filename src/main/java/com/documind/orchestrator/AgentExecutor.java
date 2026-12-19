package com.documind.orchestrator;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import com.documind.agent.Agent;
import com.documind.config.AgentProperties;
import com.documind.exception.AgentExecutionException;
import com.documind.exception.DocuMindException;
import com.documind.exception.ErrorCode;
import com.documind.model.agent.AgentExecutionStatus;
import com.documind.model.agent.AgentExecutionTrace;
import com.documind.model.agent.AgentResult;
import com.documind.model.agent.AttemptFailure;
import com.documind.util.SecretRedactor;
import com.documind.util.TextUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * Runs one agent with the configured retry policy and records its execution trace. Only exceptions flagged as
 * retryable (timeouts, transient provider errors, malformed or invalid LLM output) are retried, with exponential
 * backoff; permanent errors fail on the first attempt.
 */
@Component
public class AgentExecutor {

	private static final Logger log = LoggerFactory.getLogger(AgentExecutor.class);

	private static final int SUMMARY_CHARS = 500;

	private final AgentProperties properties;

	private final Clock clock;

	private final SecretRedactor redactor;

	private final Sleeper sleeper;

	public AgentExecutor(AgentProperties properties, Clock clock, SecretRedactor redactor,
			ObjectProvider<Sleeper> sleeper) {
		this.properties = properties;
		this.clock = clock;
		this.redactor = redactor;
		this.sleeper = sleeper.getIfAvailable(() -> duration -> Thread.sleep(duration));
	}

	public <I, O> AgentOutcome<O> execute(Agent<I, O> agent, I input) {
		Instant startedAt = clock.instant();
		long start = System.nanoTime();
		String inputSummary = summary(agent.describeInput(input));
		List<AttemptFailure> failures = new ArrayList<>();
		int maxAttempts = properties.maxAttempts();
		log.info("Agent {} started: {}", agent.name().displayName(), inputSummary);

		for (int attempt = 1; attempt <= maxAttempts; attempt++) {
			long attemptStart = System.nanoTime();
			DocuMindException error;
			try {
				AgentResult<O> result = agent.execute(input);
				if (result == null || result.output() == null) {
					throw new DocuMindException(ErrorCode.AGENT_OUTPUT_INVALID,
							agent.name().displayName() + " returned no output");
				}
				long durationMs = elapsedMs(start);
				String outputSummary = summary(agent.describeOutput(result.output()));
				List<String> warnings = result.warnings().stream().map(redactor::redact).toList();
				log.info("Agent {} succeeded in {} ms (attempt {}/{}): {}", agent.name().displayName(), durationMs,
						attempt, maxAttempts, outputSummary);
				warnings.forEach(w -> log.warn("Agent {} warning: {}", agent.name().displayName(), w));
				return new AgentOutcome<>(result.output(),
						new AgentExecutionTrace(agent.name(), agent.name().displayName(), AgentExecutionStatus.SUCCESS,
								startedAt, clock.instant(), durationMs, inputSummary, outputSummary, attempt,
								attempt - 1, failures, null, null, result.tokenUsage(), warnings),
						null);
			}
			catch (DocuMindException ex) {
				error = ex;
			}
			catch (RuntimeException ex) {
				log.error("Agent {} raised an unexpected error", agent.name().displayName(), ex);
				error = new DocuMindException(ErrorCode.INTERNAL_ERROR,
						"Unexpected " + ex.getClass().getSimpleName() + ": " + ex.getMessage(), false, List.of(), ex);
			}

			String message = redactor.redact(error.getMessage());
			boolean retry = error.retryable() && attempt < maxAttempts;
			failures.add(new AttemptFailure(attempt, error.errorCode(), message, error.retryable(),
					elapsedMs(attemptStart)));
			log.warn("Agent {} attempt {}/{} failed [{}{}]: {}{}", agent.name().displayName(), attempt, maxAttempts,
					error.errorCode(), error.retryable() ? ", retryable" : "", message,
					error.details().isEmpty() ? "" : " " + redactor.redact(error.details().toString()));
			if (retry) {
				Duration backoff = properties.backoffForRetry(attempt);
				try {
					sleeper.sleep(backoff);
					continue;
				}
				catch (InterruptedException ie) {
					Thread.currentThread().interrupt();
					error = new DocuMindException(ErrorCode.INTERNAL_ERROR, "Interrupted while waiting to retry");
					message = error.getMessage();
				}
			}
			AgentExecutionException failure = new AgentExecutionException(agent.name(),
					new DocuMindException(error.errorCode(), message, false,
							error.details().stream().map(redactor::redact).toList(), error));
			long durationMs = elapsedMs(start);
			log.error("Agent {} failed after {} attempt(s) in {} ms: {}", agent.name().displayName(), attempt,
					durationMs, message);
			return new AgentOutcome<>(null,
					new AgentExecutionTrace(agent.name(), agent.name().displayName(), AgentExecutionStatus.FAILED,
							startedAt, clock.instant(), durationMs, inputSummary, null, attempt, attempt - 1, failures,
							error.errorCode(), message, null, List.of()),
					failure);
		}
		throw new IllegalStateException("unreachable: maxAttempts must be >= 1");
	}

	private String summary(String text) {
		return TextUtils.truncate(redactor.redact(text), SUMMARY_CHARS);
	}

	private static long elapsedMs(long startNanos) {
		return Duration.ofNanos(System.nanoTime() - startNanos).toMillis();
	}

}
