package com.harvester.socialmediaharvester.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;

import org.junit.jupiter.api.Test;

import com.harvester.socialmediaharvester.service.PurgeService;

import reactor.core.publisher.Mono;

/** The timer checks whether the purge is due from start to stop, and keeps checking after a failed check. */
class PurgeTimerTest {

	private final PurgeService purges = mock(PurgeService.class);

	@Test
	void checksWhetherThePurgeIsDueEveryIntervalAndKeepsGoingAfterAFailure() {
		when(purges.runIfDue()).thenReturn(Mono.error(new IllegalStateException("database down")), Mono.empty());
		PurgeTimer timer = new PurgeTimer(purges, settings(true));

		timer.start();

		verify(purges, timeout(5_000).atLeast(3)).runIfDue();
		assertThat(timer.isRunning()).isTrue();
		timer.stop();
		assertThat(timer.isRunning()).isFalse();
	}

	@Test
	void staysOffWhenSwitchedOff() throws InterruptedException {
		PurgeTimer timer = new PurgeTimer(purges, settings(false));

		timer.start();
		Thread.sleep(50);

		verify(purges, never()).runIfDue();
		assertThat(timer.isRunning()).isFalse();
	}

	private static PurgeProperties settings(boolean timerEnabled) {
		return new PurgeProperties(3, 1000, Duration.ofMillis(5), timerEnabled, 200, 14);
	}
}
