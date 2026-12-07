package com.harvester.socialmediaharvester.support;

import java.time.Instant;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A test JVM, told apart from a later process that reuses its pid by its start time. Names the folders the JVM
 * owns, so a later JVM can tell whether their owner still runs.
 */
record TestJvm(long pid, long startedAtMillis) {

	private static final Pattern NAME = Pattern.compile("(\\d+)-(\\d+)");

	static TestJvm current() {
		return of(ProcessHandle.current()).orElseThrow();
	}

	static Optional<TestJvm> of(ProcessHandle process) {
		return process.info().startInstant().map(start -> new TestJvm(process.pid(), start.toEpochMilli()));
	}

	/** The JVM a name made by {@link #name()} stands for, if the text is one. */
	static Optional<TestJvm> parse(String name) {
		Matcher matcher = NAME.matcher(name);
		return matcher.matches()
				? Optional.of(new TestJvm(Long.parseLong(matcher.group(1)), Long.parseLong(matcher.group(2))))
				: Optional.empty();
	}

	String name() {
		return pid + "-" + startedAtMillis;
	}

	boolean isRunning() {
		return ProcessHandle.of(pid).map(process -> couldHaveStartedAt(process.info().startInstant())).orElse(false);
	}

	/** A process with this pid whose start time cannot be read counts as this JVM, so its server is never stopped. */
	boolean couldHaveStartedAt(Optional<Instant> start) {
		return start.map(instant -> instant.toEpochMilli() == startedAtMillis).orElse(true);
	}

	@Override
	public String toString() {
		return "test JVM " + pid + " started " + Instant.ofEpochMilli(startedAtMillis);
	}
}
