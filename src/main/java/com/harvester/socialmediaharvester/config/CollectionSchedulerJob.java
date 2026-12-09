package com.harvester.socialmediaharvester.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import com.harvester.socialmediaharvester.model.CollectionRun;
import com.harvester.socialmediaharvester.service.CollectionScheduler;

import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Runs a Scheduler Wake-up every interval until shutdown, dropping one that comes while the last still claims.
 * Each claimed run runs on its own, so a long run never holds up the next Wake-up.
 */
@Component
@ConditionalOnBooleanProperty(name = SchedulerProperties.PREFIX + ".enabled")
public class CollectionSchedulerJob implements SmartLifecycle {

	private static final Logger log = LoggerFactory.getLogger(CollectionSchedulerJob.class);

	private final CollectionScheduler scheduler;
	private final SchedulerProperties settings;
	private volatile Disposable wakeUps;

	public CollectionSchedulerJob(CollectionScheduler scheduler, SchedulerProperties settings) {
		this.scheduler = scheduler;
		this.settings = settings;
	}

	@Override
	public void start() {
		// The lifecycle boundary: nobody else awaits the scheduler, so it subscribes itself and logs its own errors.
		wakeUps = Flux.interval(settings.wakeUpInterval())
				.onBackpressureDrop()
				.concatMap(wakeUp -> scheduler.queueAndClaim().onErrorResume(failure -> {
					log.warn("Scheduler Wake-up failed: {}", failure.toString());
					return Flux.empty();
				}), 1)
				.flatMap(this::run)
				.subscribe();
	}

	private Mono<CollectionRun> run(CollectionRun claimed) {
		return scheduler.run(claimed).onErrorResume(failure -> {
			log.warn("Collection Run {} failed outside its run: {}", claimed.id(), failure.toString());
			return Mono.empty();
		});
	}

	@Override
	public void stop() {
		Disposable running = wakeUps;
		if (running != null) {
			running.dispose();
		}
		wakeUps = null;
	}

	@Override
	public boolean isRunning() {
		return wakeUps != null && !wakeUps.isDisposed();
	}
}
