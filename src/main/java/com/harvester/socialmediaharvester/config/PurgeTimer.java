package com.harvester.socialmediaharvester.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import com.harvester.socialmediaharvester.service.PurgeService;

import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Checks every {@code check-interval-millis} whether the daily purge is due, from startup to shutdown. A purge that is
 * still running when the next check comes holds that check back, so purges never overlap.
 */
@Component
public class PurgeTimer implements SmartLifecycle {

	private static final Logger log = LoggerFactory.getLogger(PurgeTimer.class);

	private final PurgeService purges;
	private final PurgeProperties settings;
	private volatile Disposable checks;

	public PurgeTimer(PurgeService purges, PurgeProperties settings) {
		this.purges = purges;
		this.settings = settings;
	}

	@Override
	public void start() {
		if (!settings.timerEnabled()) {
			return;
		}
		// The application lifecycle owns this subscription; stop() cancels it.
		checks = Flux.interval(settings.checkInterval())
				.onBackpressureDrop()
				.concatMap(check -> purges.runIfDue().onErrorResume(failure -> {
					log.error("Could not check whether the daily purge is due", failure);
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
