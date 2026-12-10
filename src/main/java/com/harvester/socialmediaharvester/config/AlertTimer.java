package com.harvester.socialmediaharvester.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import com.harvester.socialmediaharvester.service.AlertService;

import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Looks for problems every {@code check-interval-millis}, from startup to shutdown, raising and closing alerts. A check
 * still running when the next one is due holds it back, so checks never overlap.
 */
@Component
public class AlertTimer implements SmartLifecycle {

	private static final Logger log = LoggerFactory.getLogger(AlertTimer.class);

	private final AlertService alerts;
	private final AlertProperties settings;
	private volatile Disposable checks;

	public AlertTimer(AlertService alerts, AlertProperties settings) {
		this.alerts = alerts;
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
				.concatMap(check -> alerts.check().onErrorResume(failure -> {
					log.error("Could not check for alerts", failure);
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
