package com.harvester.socialmediaharvester.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.IntFunction;
import java.util.function.ToLongFunction;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.harvester.socialmediaharvester.client.Platform;
import com.harvester.socialmediaharvester.config.PurgeProperties;
import com.harvester.socialmediaharvester.model.DeletedRows;
import com.harvester.socialmediaharvester.model.DeletionLogEntry;
import com.harvester.socialmediaharvester.model.DeletionReason;
import com.harvester.socialmediaharvester.model.DeletionScope;
import com.harvester.socialmediaharvester.model.PurgeOverview;
import com.harvester.socialmediaharvester.model.PurgeRun;
import com.harvester.socialmediaharvester.model.PurgeRunStatus;
import com.harvester.socialmediaharvester.model.PurgeSchedule;
import com.harvester.socialmediaharvester.model.Retention;
import com.harvester.socialmediaharvester.repository.DeletionLogRepository;
import com.harvester.socialmediaharvester.repository.PurgeRunRepository;
import com.harvester.socialmediaharvester.repository.RetentionRepository;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * The daily purge (ADR 0009): once a day at the configured UTC hour it applies each Platform's retention rules in
 * batches and writes one Deletion Log entry per rule. Each due time gets a purge run row, Succeeded, Failed or
 * Missed, for the alerts module.
 */
@Service
public class PurgeService {

	private static final Logger log = LoggerFactory.getLogger(PurgeService.class);
	private static final int RECENT_RUNS = 14;

	private final RetentionRepository deletions;
	private final PurgeRunRepository purgeRuns;
	private final DeletionLogRepository deletionLog;
	private final PlatformRegistry platforms;
	private final PurgeProperties settings;
	private final PurgeSchedule schedule;
	private final Clock clock;

	public PurgeService(RetentionRepository deletions, PurgeRunRepository purgeRuns,
			DeletionLogRepository deletionLog, PlatformRegistry platforms, PurgeProperties settings, Clock clock) {
		this.deletions = deletions;
		this.purgeRuns = purgeRuns;
		this.deletionLog = deletionLog;
		this.platforms = platforms;
		this.settings = settings;
		this.schedule = new PurgeSchedule(settings.hourUtc());
		this.clock = clock;
	}

	/**
	 * Runs the purge if one is due and hasn't run, after recording the due times missed since the last one. Emits the
	 * ended purge run, Succeeded or Failed, or nothing when no purge was due.
	 */
	public Mono<PurgeRun> runIfDue() {
		return Mono.defer(() -> {
			Instant now = clock.instant();
			Instant due = schedule.latestDueAt(now);
			return purgeRuns.findLatestScheduled()
					.map(Optional::of)
					.defaultIfEmpty(Optional.empty())
					.filter(latest -> latest.isEmpty() || latest.get().scheduledFor().isBefore(due))
					.flatMap(latest -> Flux.fromIterable(missedBetween(latest, due))
							.concatMap(purgeRuns::missed)
							.then(purgeRuns.start(due, now)))
					.flatMap(this::purge);
		});
	}

	/** The last and next purge and the latest due times. */
	public Mono<PurgeOverview> overview() {
		return purgeRuns.findLatest(RECENT_RUNS).collectList().map(recent -> {
			Instant due = schedule.latestDueAt(clock.instant());
			boolean dueTimeHandled = !recent.isEmpty() && !recent.getFirst().scheduledFor().isBefore(due);
			PurgeRun lastPurge = recent.stream()
					.filter(run -> run.status() != PurgeRunStatus.MISSED)
					.findFirst()
					.orElse(null);
			return new PurgeOverview(lastPurge, dueTimeHandled ? schedule.dueAfter(due) : due, recent);
		});
	}

	/** The latest Deletion Log entries, newest first. */
	public Flux<DeletionLogEntry> latestDeletions() {
		return deletionLog.findLatest(settings.shownLogEntries());
	}

	private List<Instant> missedBetween(Optional<PurgeRun> latest, Instant due) {
		List<Instant> missed = new ArrayList<>();
		if (latest.isPresent()) {
			for (Instant dueAt = schedule.dueAfter(latest.get().scheduledFor()); dueAt.isBefore(due);
					dueAt = schedule.dueAfter(dueAt)) {
				missed.add(dueAt);
			}
		}
		return missed;
	}

	private Mono<PurgeRun> purge(PurgeRun run) {
		return Flux.fromIterable(platforms.all())
				.concatMap(platform -> applyRetention(platform, run))
				.then(Mono.defer(() -> purgeRuns.end(run.id(), PurgeRunStatus.SUCCEEDED, clock.instant(), null)))
				.onErrorResume(failure -> {
					log.error("The daily purge due at {} failed", run.scheduledFor(), failure);
					return purgeRuns.end(run.id(), PurgeRunStatus.FAILED, clock.instant(),
							failure.getClass().getSimpleName());
				});
	}

	/**
	 * The Platform's own rules first (Unavailable Posts, the plain-Handle cap), then the normalized-data cap, then
	 * Raw Payload age, each with its own Deletion Log entry.
	 */
	private Flux<Void> applyRetention(Platform platform, PurgeRun run) {
		Retention rules = platform.retention();
		String key = platform.key();
		Instant now = run.startedAt();
		List<Mono<Void>> steps = new ArrayList<>();
		if (rules.unavailablePostsDeleted()) {
			steps.add(logged(platform, run, DeletionScope.PLATFORM, DeletionReason.UNAVAILABLE_POSTS,
					inBatches(batch -> deletions.deleteUnavailablePosts(key, batch), DeletedRows::posts)));
		}
		rules.plainHandleAge().ifPresent(age -> steps.add(logged(platform, run, DeletionScope.PLAIN_HANDLES,
				DeletionReason.PLAIN_HANDLE_AGE, everythingFetchedBefore(key, now.minus(age), true))));
		steps.add(logged(platform, run, DeletionScope.PLATFORM, DeletionReason.NORMALIZED_DATA_AGE,
				everythingFetchedBefore(key, now.minus(rules.normalizedDataAge()), false)));
		steps.add(logged(platform, run, DeletionScope.PLATFORM, DeletionReason.RAW_PAYLOAD_AGE,
				rawPayloadsFetchedBefore(key, now.minus(rules.rawPayloadAge()), false, true)));
		return Flux.concat(steps);
	}

	/**
	 * Posts last fetched before the cutoff with all their rows, then the snapshots and Raw Payloads from before it,
	 * Handles' latest Raw Payloads included.
	 */
	private Mono<DeletedRows> everythingFetchedBefore(String key, Instant cutoff, boolean plainHandlesOnly) {
		Mono<DeletedRows> posts = inBatches(
				batch -> deletions.deletePostsLastFetchedBefore(key, cutoff, plainHandlesOnly, batch),
				DeletedRows::posts);
		Mono<DeletedRows> metricSnapshots = inBatches(
				batch -> deletions.deleteMetricSnapshotsObservedBefore(key, cutoff, plainHandlesOnly, batch),
				DeletedRows::metricSnapshots);
		Mono<DeletedRows> handleSnapshots = inBatches(
				batch -> deletions.deleteHandleSnapshotsObservedBefore(key, cutoff, plainHandlesOnly, batch),
				DeletedRows::handleSnapshots);
		return Flux.concat(posts, metricSnapshots, handleSnapshots,
				rawPayloadsFetchedBefore(key, cutoff, plainHandlesOnly, false))
				.reduce(DeletedRows.NONE, DeletedRows::plus);
	}

	private Mono<DeletedRows> rawPayloadsFetchedBefore(String key, Instant cutoff, boolean plainHandlesOnly,
			boolean keepLatestOfHandle) {
		return inBatches(batch -> deletions.deleteRawPayloadsFetchedBefore(key, cutoff, plainHandlesOnly,
				keepLatestOfHandle, batch), DeletedRows::rawPayloads);
	}

	/** Repeats the batch until one deletes fewer of the rows it is named for than the batch size. */
	private Mono<DeletedRows> inBatches(IntFunction<Mono<DeletedRows>> batch, ToLongFunction<DeletedRows> batched) {
		int size = settings.batchSize();
		return Mono.defer(() -> batch.apply(size))
				.expand(deleted -> batched.applyAsLong(deleted) < size ? Mono.empty() : batch.apply(size))
				.reduce(DeletedRows.NONE, DeletedRows::plus);
	}

	private Mono<Void> logged(Platform platform, PurgeRun run, DeletionScope scope, DeletionReason reason,
			Mono<DeletedRows> deletion) {
		return deletion.flatMap(deleted -> {
			Instant completedAt = clock.instant();
			log.info("Purge due at {}: {} {} {} deleted {} rows in {}", run.scheduledFor(), platform.key(), scope,
					reason, deleted.total(), Duration.between(run.startedAt(), completedAt));
			return deletionLog.save(new DeletionLogEntry(null, run.id(), platform.key(), scope, reason,
					run.startedAt(), completedAt, deleted, null));
		});
	}
}
