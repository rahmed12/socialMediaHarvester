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
import com.harvester.socialmediaharvester.exception.PlatformPurgeNotConfirmedException;
import com.harvester.socialmediaharvester.model.DataDeletionRequest;
import com.harvester.socialmediaharvester.model.DeletedRows;
import com.harvester.socialmediaharvester.model.DeletionLogEntry;
import com.harvester.socialmediaharvester.model.DeletionReason;
import com.harvester.socialmediaharvester.model.DeletionScope;
import com.harvester.socialmediaharvester.model.PlatformPurge;
import com.harvester.socialmediaharvester.model.PurgeOverview;
import com.harvester.socialmediaharvester.model.PurgeRun;
import com.harvester.socialmediaharvester.model.PurgeRunStatus;
import com.harvester.socialmediaharvester.model.PurgeSchedule;
import com.harvester.socialmediaharvester.model.Retention;
import com.harvester.socialmediaharvester.repository.DataDeletionRequestRepository;
import com.harvester.socialmediaharvester.repository.DeletionLogRepository;
import com.harvester.socialmediaharvester.repository.PlatformPurgeRepository;
import com.harvester.socialmediaharvester.repository.PurgeRunRepository;
import com.harvester.socialmediaharvester.repository.RetentionRepository;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * The daily purge (ADR 0009): once a day at the configured UTC hour it applies each Platform's retention rules in
 * batches and writes one Deletion Log entry per rule. It also carries out the whole-Platform purges Admins asked for
 * since. Each due time gets a purge run row, Succeeded, Failed or Missed, for the alerts module.
 */
@Service
public class PurgeService {

	private static final Logger log = LoggerFactory.getLogger(PurgeService.class);

	private final RetentionRepository deletions;
	private final PurgeRunRepository purgeRuns;
	private final DeletionLogRepository deletionLog;
	private final PlatformPurgeRepository platformPurges;
	private final DataDeletionRequestRepository deletionRequests;
	private final PlatformRegistry platforms;
	private final PurgeProperties settings;
	private final PurgeSchedule schedule;
	private final Clock clock;

	public PurgeService(RetentionRepository deletions, PurgeRunRepository purgeRuns,
			DeletionLogRepository deletionLog, PlatformPurgeRepository platformPurges,
			DataDeletionRequestRepository deletionRequests, PlatformRegistry platforms, PurgeProperties settings,
			Clock clock) {
		this.deletions = deletions;
		this.purgeRuns = purgeRuns;
		this.deletionLog = deletionLog;
		this.platformPurges = platformPurges;
		this.deletionRequests = deletionRequests;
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

	/** The last and next purge, the latest due times and the whole-Platform purges waiting for the next purge. */
	public Mono<PurgeOverview> overview() {
		return Mono.zip(purgeRuns.findLatest(settings.shownRuns()).collectList(),
				platformPurges.findPending().collectList())
				.map(found -> {
					List<PurgeRun> recent = found.getT1();
					Instant due = schedule.latestDueAt(clock.instant());
					boolean dueTimeHandled = !recent.isEmpty() && !recent.getFirst().scheduledFor().isBefore(due);
					PurgeRun lastPurge = recent.stream()
							.filter(run -> run.status() != PurgeRunStatus.MISSED)
							.findFirst()
							.orElse(null);
					return new PurgeOverview(lastPurge, dueTimeHandled ? schedule.dueAfter(due) : due, recent,
							found.getT2());
				});
	}

	/**
	 * Asks for a whole-Platform purge, which the next daily purge carries out (ADR 0009: deletions on demand wait
	 * for it). The confirmation must be the Platform's name; a Platform switched off can be purged too. Emits the
	 * request waiting, the one already waiting for the Platform if there is one.
	 */
	public Mono<PlatformPurge> requestPlatformPurge(String platformKey, String confirmation) {
		return Mono.defer(() -> {
			Platform platform = platforms.known(platformKey);
			if (confirmation == null || !platform.displayName().equals(confirmation.strip())) {
				return Mono.error(new PlatformPurgeNotConfirmedException(platform.displayName()));
			}
			return platformPurges.request(platform.key(), clock.instant());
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

	/** Whole-Platform purges first, then Data Deletion Requests, then each Platform's retention rules. */
	private Mono<PurgeRun> purge(PurgeRun run) {
		return platformPurges.findPending()
				.concatMap(request -> purgeWholePlatform(request, run))
				.thenMany(deletionRequests.findPending())
				.concatMap(request -> carryOut(request, run))
				.thenMany(Flux.fromIterable(platforms.all()))
				.concatMap(platform -> applyRetention(platform, run))
				.then(Mono.defer(() -> purgeRuns.end(run.id(), PurgeRunStatus.SUCCEEDED, clock.instant(), null)))
				.onErrorResume(failure -> {
					log.error("The daily purge due at {} failed", run.scheduledFor(), failure);
					return purgeRuns.end(run.id(), PurgeRunStatus.FAILED, clock.instant(),
							failure.getClass().getSimpleName());
				});
	}

	/**
	 * The Platform's own rules first (Unavailable Posts, Revoked Authorizations, the plain-Handle cap), then the
	 * normalized-data cap, then Raw Payload age, each with its own Deletion Log entry.
	 */
	private Flux<Void> applyRetention(Platform platform, PurgeRun run) {
		Retention rules = platform.retention();
		String key = platform.key();
		Instant now = run.startedAt();
		List<Mono<Void>> steps = new ArrayList<>();
		if (rules.unavailablePostsDeleted()) {
			steps.add(logged(key, run, now, DeletionScope.PLATFORM, DeletionReason.UNAVAILABLE_POSTS,
					inBatches(batch -> deletions.deleteUnavailablePosts(key, batch), DeletedRows::posts)));
		}
		if (rules.revokedAuthorizationDataDeleted()) {
			Instant cutoff = now.minus(rules.plainHandleAge().orElse(rules.normalizedDataAge()));
			steps.add(logged(key, run, now, DeletionScope.REVOKED_AUTHORIZATIONS,
					DeletionReason.REVOKED_AUTHORIZATION, fetchedUnderRevokedAuthorizations(key, cutoff)));
		}
		rules.plainHandleAge().ifPresent(age -> steps.add(logged(key, run, now, DeletionScope.PLAIN_HANDLES,
				DeletionReason.PLAIN_HANDLE_AGE, everythingFetchedBefore(key, now.minus(age), true))));
		steps.add(logged(key, run, now, DeletionScope.PLATFORM, DeletionReason.NORMALIZED_DATA_AGE,
				everythingFetchedBefore(key, now.minus(rules.normalizedDataAge()), false)));
		steps.add(logged(key, run, now, DeletionScope.PLATFORM, DeletionReason.RAW_PAYLOAD_AGE,
				rawPayloadsFetchedBefore(key, now.minus(rules.rawPayloadAge()), false, true)));
		return Flux.concat(steps);
	}

	/**
	 * Everything collected from the Platform: Posts with their Metric Snapshots and Raw Payloads, then Handle
	 * Snapshots, then the Raw Payloads left (the Handles' own). Handles, Brands and Authorizations stay. Logged with
	 * the time the Admin asked, then marked done; a purge that fails leaves the request waiting for the next one.
	 */
	private Mono<Void> purgeWholePlatform(PlatformPurge request, PurgeRun run) {
		String key = request.platformKey();
		Mono<DeletedRows> deletion = Flux.concat(
				inBatches(batch -> deletions.deleteEveryPost(key, batch), DeletedRows::posts),
				inBatches(batch -> deletions.deleteEveryHandleSnapshot(key, batch), DeletedRows::handleSnapshots),
				inBatches(batch -> deletions.deleteEveryRawPayload(key, batch), DeletedRows::rawPayloads))
				.reduce(DeletedRows.NONE, DeletedRows::plus);
		return logged(key, run, request.requestedAt(), DeletionScope.PLATFORM, DeletionReason.WHOLE_PLATFORM_PURGE,
				deletion)
				.then(Mono.defer(() -> platformPurges.complete(request.id(), run.id(), clock.instant())));
	}

	/**
	 * Everything read with the tokens of the Authorizations a Data Deletion Request covers, Public Data included:
	 * Posts known only from those reads, then Handle Snapshots, Metric Snapshots and Raw Payloads. A Post the System
	 * Credential also fetched stays, now resting on its newest Public Raw Payload that stays. Logged per Platform with
	 * the request's time and confirmation code, then the request marked done.
	 */
	private Mono<Void> carryOut(DataDeletionRequest request, PurgeRun run) {
		long id = request.id();
		return Flux.fromIterable(request.platformKeys())
				.concatMap(key -> logged(key, run, request.requestedAt(), DeletionScope.PERSONS_AUTHORIZATIONS,
						DeletionReason.DATA_DELETION_REQUEST, request.confirmationCode(),
						deletions.repointPostsOfDeletionRequest(key, id).then(Flux.concat(
								inBatches(batch -> deletions.deletePostsOfDeletionRequest(key, id, batch),
										DeletedRows::posts),
								inBatches(batch -> deletions.deleteHandleSnapshotsOfDeletionRequest(key, id, batch),
										DeletedRows::handleSnapshots),
								inBatches(batch -> deletions.deleteMetricSnapshotsOfDeletionRequest(key, id, batch),
										DeletedRows::metricSnapshots),
								inBatches(batch -> deletions.deleteRawPayloadsOfDeletionRequest(key, id, batch),
										DeletedRows::rawPayloads))
								.reduce(DeletedRows.NONE, DeletedRows::plus))))
				.then(Mono.defer(() -> deletionRequests.complete(request.id(), run.id(), clock.instant())));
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
			boolean keepLatest) {
		return inBatches(batch -> deletions.deleteRawPayloadsFetchedBefore(key, cutoff, plainHandlesOnly,
				keepLatest, batch), DeletedRows::rawPayloads);
	}

	/**
	 * Every Revoked Authorization's Private Data, and what else was fetched under it before the cutoff: Metric
	 * Snapshots, then Raw Payloads. Every purge looks at every Revoked Authorization: what one fetched goes once it
	 * passes the cutoff, even after the Handle was reconnected.
	 */
	private Mono<DeletedRows> fetchedUnderRevokedAuthorizations(String key, Instant cutoff) {
		return Flux.concat(
				inBatches(batch -> deletions.deleteMetricSnapshotsOfRevokedAuthorizations(key, cutoff, batch),
						DeletedRows::metricSnapshots),
				inBatches(batch -> deletions.deleteRawPayloadsOfRevokedAuthorizations(key, cutoff, batch),
						DeletedRows::rawPayloads))
				.reduce(DeletedRows.NONE, DeletedRows::plus);
	}

	/** Repeats the batch until one deletes fewer of the rows it is named for than the batch size. */
	private Mono<DeletedRows> inBatches(IntFunction<Mono<DeletedRows>> batch, ToLongFunction<DeletedRows> batched) {
		int size = settings.batchSize();
		return Mono.defer(() -> batch.apply(size))
				.expand(deleted -> batched.applyAsLong(deleted) < size ? Mono.empty() : batch.apply(size))
				.reduce(DeletedRows.NONE, DeletedRows::plus);
	}

	/** Runs the deletion and logs it, as requested at {@code requestedAt}: the purge's start, or an Admin's request. */
	private Mono<Void> logged(String platformKey, PurgeRun run, Instant requestedAt, DeletionScope scope,
			DeletionReason reason, Mono<DeletedRows> deletion) {
		return logged(platformKey, run, requestedAt, scope, reason, null, deletion);
	}

	/** Like the other, with the confirmation code a Meta Data Deletion Request was answered with. */
	private Mono<Void> logged(String platformKey, PurgeRun run, Instant requestedAt, DeletionScope scope,
			DeletionReason reason, String confirmationCode, Mono<DeletedRows> deletion) {
		return deletion.flatMap(deleted -> {
			Instant completedAt = clock.instant();
			log.info("Purge due at {}: {} {} {} deleted {} rows in {}", run.scheduledFor(), platformKey, scope,
					reason, deleted.total(), Duration.between(run.startedAt(), completedAt));
			return deletionLog.save(new DeletionLogEntry(null, run.id(), platformKey, scope, reason, requestedAt,
					completedAt, deleted, confirmationCode));
		});
	}
}
