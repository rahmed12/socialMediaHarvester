package com.harvester.socialmediaharvester.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;

import org.junit.jupiter.api.Test;

import com.harvester.socialmediaharvester.service.AuthorizationService;

import reactor.core.publisher.Mono;

/** The timer makes long-Expired Authorizations Revoked from start to stop, and keeps going after a failed check. */
class ExpiredAuthorizationTimerTest {

	private final AuthorizationService authorizations = mock(AuthorizationService.class);

	@Test
	void checksEveryIntervalAndKeepsGoingAfterAFailure() {
		when(authorizations.revokeLongExpired()).thenReturn(Mono.error(new IllegalStateException("database down")),
				Mono.just(0L));
		ExpiredAuthorizationTimer timer = new ExpiredAuthorizationTimer(authorizations, settings(true));

		timer.start();

		verify(authorizations, timeout(5_000).atLeast(3)).revokeLongExpired();
		assertThat(timer.isRunning()).isTrue();
		timer.stop();
		assertThat(timer.isRunning()).isFalse();
	}

	@Test
	void staysOffWhenSwitchedOff() throws InterruptedException {
		ExpiredAuthorizationTimer timer = new ExpiredAuthorizationTimer(authorizations, settings(false));

		timer.start();
		Thread.sleep(50);

		verify(authorizations, never()).revokeLongExpired();
		assertThat(timer.isRunning()).isFalse();
	}

	private static AuthorizationProperties settings(boolean timerEnabled) {
		return new AuthorizationProperties(Duration.ofMinutes(5), Duration.ofMillis(5), timerEnabled);
	}
}
