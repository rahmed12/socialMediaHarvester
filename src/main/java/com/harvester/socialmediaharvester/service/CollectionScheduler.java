package com.harvester.socialmediaharvester.service;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;

import com.harvester.socialmediaharvester.client.Platform;
import com.harvester.socialmediaharvester.config.SchedulerProperties;
import com.harvester.socialmediaharvester.model.CollectionRun;
import com.harvester.socialmediaharvester.model.CollectionRunKind;
import com.harvester.socialmediaharvester.model.Handle;
import com.harvester.socialmediaharvester.model.HandleSchedule;
import com.harvester.socialmediaharvester.repository.CollectionRunQueueRepository;
import com.harvester.socialmediaharvester.repository.CollectionScheduleRepository;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * The scheduler (ADR 0008). Each Scheduler Wake-up queues the regular runs whose Collection Schedule time has come,
 * then claims from the queue, Platform by Platform, the runs that may start: Manual Runs first, then most overdue
 * first, each kind only while the Rate Limit has room for it, and no more than the Platform's {@code max-parallel-runs}
 * at once. It also queues a Retention Refresh for Authorized Handles whose Frozen Posts are due one (ADR 0009), claimed
 * only once no Collection Run waits on the Platform. Claims happen in the database, so several app instances on one
 * database never run the same run.
 */
@Service
public class CollectionScheduler {

	private static final Logger log = LoggerFactory.getLogger(CollectionScheduler.class);

	private final String instanceName = "harvester-" + UUID.randomUUID();
	private final CollectionScheduleRepository schedules;
	private final CollectionScheduleService scheduleService;
	private final CollectionRunQueueRepository queue;
	private final CollectionRunService runs;
	private final PlatformRegistry platforms;
	private final RateLimitService rateLimits;
	private final TransactionalOperator transactions;
	private final SchedulerProperties settings;
	private final Clock clock;

	public CollectionScheduler(CollectionScheduleRepository schedules, CollectionScheduleService scheduleService,
			CollectionRunQueueRepository queue, CollectionRunService runs, PlatformRegistry platforms,
			RateLimitService rateLimits, TransactionalOperator transactions, SchedulerProperties settings,
			Clock clock) {
		this.schedules = schedules;
		this.scheduleService = scheduleService;
		this.queue = queue;
		this.runs = runs;
		this.platforms = platforms;
		this.rateLimits = rateLimits;
		this.transactions = transactions;
		this.settings = settings;
		this.clock = clock;
	}

	/**
	 * One Scheduler Wake-up up to the start of runs: queues the runs that fell due and emits the runs this instance
	 * claimed, which the caller hands to {@link #run}.
	 */
	public Flux<CollectionRun> queueAndClaim() {
		return Mono.defer(() -> {
			Instant now = clock.instant();
			return schedules.handlesWithoutSchedule().concatMap(this::giveDefault)
					.then(queue.failRunningSince(now.minus(settings.staleRunAfter()), now))
					.then(queue.dropQueuedOfInactiveHandles())
					.then(queueDueRuns(now))
					.then(queueRetentionRefreshes(now))
					.thenReturn(now);
		}).flatMapMany(now -> Flux.fromIterable(platforms.allSwitchedOn()).concatMap(platform -> claim(platform, now)));
	}

	/** A Handle whose Platform plug-in is gone gets no schedule; the others still do. */
	private Mono<Void> giveDefault(Handle handle) {
		return scheduleService.giveDefault(handle).onErrorResume(failure -> {
			log.warn("Handle {} got no Collection Schedule: {}", handle.id(), failure.toString());
			return Mono.empty();
		});
	}

	/** Runs a claimed run to its end. */
	public Mono<CollectionRun> run(CollectionRun claimed) {
		return runs.runClaimed(claimed);
	}

	private Mono<Void> queueDueRuns(Instant now) {
		return transactions.transactional(schedules.lockDue(now).concatMap(due -> queueOrSkip(due, now))).then();
	}

	/** A Retention Refresh for each Authorized Handle with a Frozen Post due one, on Platforms that have it. */
	private Mono<Void> queueRetentionRefreshes(Instant now) {
		return Flux.fromIterable(platforms.allSwitchedOn())
				.concatMap(platform -> Mono.justOrEmpty(platform.retention().retentionRefreshAge())
						.flatMap(age -> queue.queueRetentionRefreshes(platform.key(),
								platform.defaultTrackingWindowDays(), now.minus(age), now)))
				.then();
	}

	/**
	 * A run time found more than {@code missed-after} late was missed while the app was down: it is skipped, since
	 * the next run rescans the whole Tracking Window (ADR 0001). Either way the next time is the schedule's first one
	 * after now, so a late Wake-up never shifts later ones.
	 */
	private Mono<Void> queueOrSkip(HandleSchedule due, Instant now) {
		Optional<Platform> platform = platforms.allSwitchedOn().stream()
				.filter(candidate -> candidate.key().equals(due.platformKey()))
				.findFirst();
		boolean missed = due.nextRunAt().plus(settings.missedAfter()).isBefore(now);
		Mono<Boolean> queued = Mono.just(false);
		if (missed) {
			log.info("Skipping the run of Handle {} due at {}: missed while the app was down", due.handleId(),
					due.nextRunAt());
		}
		else if (platform.isPresent()) {
			queued = queue.queueScheduled(due.handleId(), platform.get().defaultTrackingWindowDays(), due.nextRunAt());
		}
		Instant next = due.schedule().nextAfter(now).orElseThrow();
		return queued.then(schedules.setNextRunAt(due.handleId(), next));
	}

	private Flux<CollectionRun> claim(Platform platform, Instant now) {
		return Mono.zip(rateLimits.hasRoom(platform, CollectionRunKind.MANUAL),
				rateLimits.hasRoom(platform, CollectionRunKind.SCHEDULED))
				.flatMap(room -> transactions.transactional(queue.claim(platform.key(),
						platform.scheduling().parallelRunLimit(), room.getT1(), room.getT2(), now, instanceName)
						.collectList()))
				.flatMapIterable(claimed -> claimed);
	}
}
