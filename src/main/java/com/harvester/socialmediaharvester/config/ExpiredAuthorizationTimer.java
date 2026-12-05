package com.harvester.socialmediaharvester.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import com.harvester.socialmediaharvester.service.AuthorizationService;

import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Every {@code expiry-check-interval}, from startup to shutdown, makes Revoked the Expired Authorizations not
 * reconnected within their Platform's set number of days (ADR 0005). A check still running when the next one is due
 * holds it back, so checks never overlap.
 */
@Component
public class ExpiredAuthorizationTimer implements SmartLifecycle {

	private static final Logger log = LoggerFactory.getLogger(ExpiredAuthorizationTimer.class);

	private final AuthorizationService authorizations;
	private final AuthorizationProperties settings;
	private volatile Disposable checks;

	public ExpiredAuthorizationTimer(AuthorizationService authorizations, AuthorizationProperties settings) {
		this.authorizations = authorizations;
		this.settings = settings;
	}

	@Override
	public void start() {
		if (!settings.expiryTimerEnabled()) {
			return;
		}
		// The application lifecycle owns this subscription; stop() cancels it.
		checks = Flux.interval(settings.expiryCheckInterval())
				.onBackpressureDrop()
				.concatMap(check -> authorizations.revokeLongExpired().onErrorResume(failure -> {
					log.error("Could not revoke long-Expired Authorizations", failure);
					return Mono.empty();
				}), 0)
				.subscribe();
	}

	@Override
	public void stop() {
		Disposable running = checks;
		if (running != null) {
			running.dispose();
			checks = null;
		}
	}

	@Override
	public boolean isRunning() {
		return checks != null;
	}
}
