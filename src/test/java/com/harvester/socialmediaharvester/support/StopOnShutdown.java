package com.harvester.socialmediaharvester.support;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * What {@link MockedApp} started and how to stop each, stopped last first by a shutdown hook. A JVM's shutdown hook
 * runs beside its main thread, so a start the hook interrupts finishes first and is stopped too, and none follows.
 */
final class StopOnShutdown {

	private final Deque<Runnable> stops = new ArrayDeque<>();
	private boolean stopping;

	/** Starts something and remembers how to stop it; refuses once stopping has begun. */
	synchronized <T> T start(Supplier<T> start, Consumer<T> stop) {
		if (stopping) {
			throw new IllegalStateException("Stopping, so nothing more starts");
		}
		T started = start.get();
		stops.push(() -> stop.accept(started));
		return started;
	}

	/** Whether {@link #stopAll} has begun. */
	synchronized boolean stopping() {
		return stopping;
	}

	/** Stops everything started, last first; a stop that fails is reported, and the rest still run. */
	synchronized void stopAll() {
		stopping = true;
		while (!stops.isEmpty()) {
			try {
				stops.pop().run();
			}
			catch (RuntimeException failure) {
				System.err.println("Could not stop part of the mocked app: " + failure);
			}
		}
	}
}
