package com.harvester.socialmediaharvester.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;

import org.junit.jupiter.api.Test;

/** What {@link MockedApp} started, stopped once, last first, even when the stop comes in the middle of a start. */
class StopOnShutdownTest {

	private final List<String> stopped = new CopyOnWriteArrayList<>();
	private final StopOnShutdown stops = new StopOnShutdown();

	@Test
	void whatStartedLastStopsFirst() {
		stops.start(() -> "database", stopped::add);
		stops.start(() -> "app", stopped::add);

		stops.stopAll();
		stops.stopAll();

		assertThat(stopped).containsExactly("app", "database");
	}

	@Test
	void nothingStartsOnceStoppingHasBegun() {
		stops.stopAll();
		List<String> started = new CopyOnWriteArrayList<>();

		assertThatThrownBy(() -> stops.start(() -> started.add("app"), ignored -> stopped.add("app")))
				.isInstanceOf(IllegalStateException.class);
		assertThat(started).isEmpty();
	}

	@Test
	void aStopDuringAStartWaitsForItAndThenStopsWhatItStarted() throws InterruptedException {
		CountDownLatch starting = new CountDownLatch(1);
		CountDownLatch finishStarting = new CountDownLatch(1);
		Thread main = Thread.ofPlatform().start(() -> stops.start(() -> {
			starting.countDown();
			awaitQuietly(finishStarting);
			return "database";
		}, stopped::add));
		starting.await();

		Thread hook = Thread.ofPlatform().start(stops::stopAll);
		while (hook.getState() != Thread.State.BLOCKED) {
			Thread.onSpinWait();
		}
		assertThat(stopped).as("stopped while the start is still running").isEmpty();
		finishStarting.countDown();
		main.join();
		hook.join();

		assertThat(stopped).containsExactly("database");
	}

	@Test
	void aStopThatFailsKeepsNoneOfTheOthersFromRunning() {
		stops.start(() -> "database", stopped::add);
		stops.start(() -> "app", app -> {
			throw new IllegalStateException("could not stop the app");
		});

		stops.stopAll();

		assertThat(stopped).containsExactly("database");
	}

	private static void awaitQuietly(CountDownLatch latch) {
		try {
			latch.await();
		}
		catch (InterruptedException interrupted) {
			Thread.currentThread().interrupt();
		}
	}
}
