package com.harvester.socialmediaharvester.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;

import org.junit.jupiter.api.Test;

import com.harvester.socialmediaharvester.service.AlertService;

import reactor.core.publisher.Mono;

/** The timer looks for problems from start to stop, and keeps looking after a failed check. */
class AlertTimerTest {

	private final AlertService alerts = mock(AlertService.class);

	@Test
	void checksEveryIntervalAndKeepsGoingAfterAFailure() {
		when(alerts.check()).thenReturn(Mono.error(new IllegalStateException("database down")), Mono.empty());
		AlertTimer timer = new AlertTimer(alerts, settings(true));

		timer.start();

		verify(alerts, timeout(5_000).atLeast(3)).check();
		assertThat(timer.isRunning()).isTrue();
		timer.stop();
		assertThat(timer.isRunning()).isFalse();
	}

	@Test
	void staysOffWhenSwitchedOff() throws InterruptedException {
		AlertTimer timer = new AlertTimer(alerts, settings(false));

		timer.start();
		Thread.sleep(50);

		verify(alerts, never()).check();
		assertThat(timer.isRunning()).isFalse();
	}

	private static AlertProperties settings(boolean timerEnabled) {
		return new AlertProperties(Duration.ofMillis(5), timerEnabled, Duration.ofHours(1), Duration.ofHours(6), 100,
				"harvester@harvester.test", 2, 14);
	}
}
