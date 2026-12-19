package com.documind.orchestrator;

import java.time.Duration;

/** Abstraction over {@link Thread#sleep} so retry backoff can be skipped in tests. */
@FunctionalInterface
public interface Sleeper {

	void sleep(Duration duration) throws InterruptedException;

}
