package com.harvester.socialmediaharvester.service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.harvester.socialmediaharvester.client.Platform;
import com.harvester.socialmediaharvester.config.CollectionRunsScreenProperties;
import com.harvester.socialmediaharvester.exception.HandleNotFoundException;
import com.harvester.socialmediaharvester.exception.PlatformAccountNotFoundException;
import com.harvester.socialmediaharvester.model.CollectionRun;
import com.harvester.socialmediaharvester.model.CollectionRunKind;
import com.harvester.socialmediaharvester.model.CollectionRunStatus;
import com.harvester.socialmediaharvester.model.CollectionRunSummary;
import com.harvester.socialmediaharvester.model.Handle;
import com.harvester.socialmediaharvester.model.Harvest;
import com.harvester.socialmediaharvester.model.HarvestRequest;
import com.harvester.socialmediaharvester.model.HarvestedPayload;
import com.harvester.socialmediaharvester.model.OwnerAccess;
import com.harvester.socialmediaharvester.model.RawPayload;
import com.harvester.socialmediaharvester.model.RunQueueOverview;
import com.harvester.socialmediaharvester.repository.CollectionRunListRepository;
import com.harvester.socialmediaharvester.repository.CollectionRunQueueRepository;
import com.harvester.socialmediaharvester.repository.CollectionRunRepository;
import com.harvester.socialmediaharvester.repository.HandleRepository;
import com.harvester.socialmediaharvester.repository.PostRepository;
import com.harvester.socialmediaharvester.repository.RawPayloadRepository;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Collection Runs: the Platform's Harvester collects the Handle's whole Tracking Window (ADR 0001), then each
 * payload is stored as a Raw Payload first and normalized right after it, Post by Post (ADR 0003). A Post that
 * fails to normalize is logged and skipped; the run goes on. A Post the Harvest says is gone becomes an Unavailable
 * Post. A Platform failure that outlasts the Harvester's retries ends the run Failed; a lasting problem with the
 * Handle's account also makes it a Stopped Handle.
 */
@Service
public class CollectionRunService {

	private static final Logger log = LoggerFactory.getLogger(CollectionRunService.class);

	private static final int MAX_LOGGED_CAUSES = 5;

	private final HandleRepository handles;
	private final CollectionRunRepository runs;
	private final CollectionRunListRepository runLists;
	private final RawPayloadRepository rawPayloads;
	private final PostRepository posts;
	private final Normalizer normalizer;
	private final PlatformRegistry platforms;
	private final RateLimitService rateLimits;
	private final AuthorizationService authorizations;
	private final CollectionRunQueueRepository queue;
	private final CollectionRunsScreenProperties screen;
	private final Clock clock;

	public CollectionRunService(HandleRepository handles, CollectionRunRepository runs,
			CollectionRunListRepository runLists, RawPayloadRepository rawPayloads, PostRepository posts,
			Normalizer normalizer, PlatformRegistry platforms, RateLimitService rateLimits,
			AuthorizationService authorizations, CollectionRunQueueRepository queue,
			CollectionRunsScreenProperties screen, Clock clock) {
		this.handles = handles;
		this.screen = screen;
		this.runs = runs;
		this.queue = queue;
		this.runLists = runLists;
		this.rawPayloads = rawPayloads;
		this.posts = posts;
		this.normalizer = normalizer;
		this.platforms = platforms;
		this.rateLimits = rateLimits;
		this.authorizations = authorizations;
		this.clock = clock;
	}

	/**
	 * Runs a run claimed from the queue and gives it back once it has ended. A run that ends Partial gets a fresh
	 * run of its kind from the start, queued for when the Platform's Rate Limit allows again; a Manual Run's keeps
	 * its Tracking Window Override.
	 */
	public Mono<CollectionRun> runClaimed(CollectionRun claimed) {
		return handles.findById(claimed.handleId())
				.flatMap(handle -> Mono.fromSupplier(() -> platforms.findSwitchedOn(handle.platformKey()))
						.flatMap(platform -> platform
								.map(on -> collect(claimed, handle, on)
										.flatMap(ended -> queueFreshRunIfPartial(ended, on)))
								.orElseGet(() -> switchedOffSinceClaimed(claimed, handle))));
	}

	private Mono<CollectionRun> switchedOffSinceClaimed(CollectionRun claimed, Handle handle) {
		log.warn("Collection Run {} could not start: Platform {} is unknown or switched off", claimed.id(),
				handle.platformKey());
		return Mono.fromSupplier(() -> claimed.failed(clock.instant())).flatMap(runs::save);
	}

	/** A partial Retention Refresh is not re-queued: the scheduler queues another while Posts are still due. */
	private Mono<CollectionRun> queueFreshRunIfPartial(CollectionRun ended, Platform platform) {
		if (ended.status() != CollectionRunStatus.PARTIAL || ended.kind() == CollectionRunKind.RETENTION_REFRESH) {
			return Mono.just(ended);
		}
		return Mono.defer(() -> {
			Instant nextRoom = rateLimits.nextRoomAfter(platform, clock.instant());
			int defaultDays = platform.defaultTrackingWindowDays();
			return ended.kind() == CollectionRunKind.MANUAL
					? queue.queueManual(ended.handleId(), ended.overrideDays(), defaultDays, nextRoom).then()
					: queue.queueScheduled(ended.handleId(), defaultDays, nextRoom).then();
		}).thenReturn(ended);
	}

	/** The Collection Runs screen: the queue in claim order and the latest runs that started. */
	public Mono<RunQueueOverview> queueAndRecent() {
		return Mono.zip(runLists.findQueued().collectList(), runLists.findRecent(screen.recentRuns()).collectList())
				.map(both -> new RunQueueOverview(both.getT1(), both.getT2()));
	}

	/** The Handle's Collection Runs, the latest first. Fails with {@link HandleNotFoundException}. */
	public Flux<CollectionRunSummary> findAllOfHandle(long handleId) {
		return findHandle(handleId).thenMany(runLists.findAllOfHandle(handleId));
	}

	private Mono<Handle> findHandle(long handleId) {
		return handles.findNotRemoved(handleId).switchIfEmpty(Mono.error(HandleNotFoundException::new));
	}

	/** An Authorized Handle's run is read with the owner's token, and is also its Authorization's health check. */
	private Mono<CollectionRun> collect(CollectionRun run, Handle handle, Platform platform) {
		return authorizations.accessForRun(handle, platform)
				.map(Optional::of)
				.defaultIfEmpty(Optional.empty())
				.flatMap(access -> postsToFetch(run, handle, platform, access.isPresent())
						.flatMap(tracked -> run.kind() == CollectionRunKind.RETENTION_REFRESH && tracked.isEmpty()
								? Mono.fromSupplier(() -> run.ended(CollectionRunStatus.COMPLETED, 0, 0,
										clock.instant()))
								: harvest(run, handle, platform, tracked, access.orElse(null))))
				.onErrorResume(PlatformAccountNotFoundException.class, failure -> {
					log.warn("Collection Run {} on Handle {} failed and the Handle is stopped: {}", run.id(),
							handle.id(), failure.getMessage());
					return handles.save(handle.stopped()).then(Mono.fromSupplier(() -> run.failed(clock.instant())));
				})
				.onErrorResume(failure -> {
					log.warn("Collection Run {} on Handle {} failed: {}", run.id(), handle.id(), withCauses(failure));
					return Mono.fromSupplier(() -> run.failed(clock.instant()));
				})
				.flatMap(runs::save);
	}

	/**
	 * The failure and each of its causes on one line, so the log says why without a stack trace: the Platform's
	 * reason is usually in a cause.
	 */
	static String withCauses(Throwable failure) {
		StringBuilder line = new StringBuilder(failure.toString());
		Throwable cause = failure.getCause();
		for (int depth = 0; cause != null && cause != failure && depth < MAX_LOGGED_CAUSES; depth++) {
			line.append("; caused by ").append(cause);
			cause = cause.getCause();
		}
		return line.toString();
	}

	/**
	 * The Posts the Harvester re-fetches besides those it finds in the window: a Collection Run's Tracked Posts, or a
	 * Retention Refresh's Frozen Posts whose last fetch is old enough. A Retention Refresh of a Handle no longer
	 * Authorized re-fetches nothing: a plain Handle's Frozen Posts are deleted, not refreshed (ADR 0009).
	 */
	private Mono<List<String>> postsToFetch(CollectionRun run, Handle handle, Platform platform,
			boolean authorized) {
		if (run.kind() != CollectionRunKind.RETENTION_REFRESH) {
			return posts.findTrackedPostIds(handle.id(), run.trackingWindowStart()).collectList();
		}
		return Mono.justOrEmpty(platform.retention().retentionRefreshAge())
				.filter(age -> authorized)
				.flatMap(age -> posts.findRetentionRefreshDue(handle.id(), run.trackingWindowStart(),
						run.startedAt().minus(age)).collectList())
				.defaultIfEmpty(List.of());
	}

	/**
	 * {@code access} is {@code null} for a plain Handle. A Retention Refresh's window starts when it starts, so it
	 * collects no new Post, only the Frozen ones it re-fetches.
	 */
	private Mono<CollectionRun> harvest(CollectionRun run, Handle handle, Platform platform,
			List<String> trackedPostIds, OwnerAccess access) {
		Instant windowStart = run.kind() == CollectionRunKind.RETENTION_REFRESH ? run.startedAt()
				: run.trackingWindowStart();
		HarvestRequest request = new HarvestRequest(handle.platformAccountId(), windowStart,
				trackedPostIds, handle.name(), access == null ? null : access.accessToken());
		Long authorizationId = access == null ? null : access.authorizationId();
		return platform.harvester().harvest(request, rateLimits.counterFor(platform, run.kind()))
				.flatMap(harvest -> (access == null ? Mono.<Void>empty() : authorizations.afterRun(access, harvest))
						.then(store(run, handle, platform, harvest, authorizationId))
						.flatMap(postsCollected -> markGone(handle, harvest).thenReturn(postsCollected))
						.map(postsCollected -> run.ended(outcome(harvest), harvest.cost(), postsCollected,
								clock.instant())));
	}

	/** Every Post the Platform says is gone becomes an Unavailable Post, as of now. */
	private Mono<Void> markGone(Handle handle, Harvest harvest) {
		return Flux.fromIterable(harvest.gone())
				.concatMap(platformPostId -> posts.markUnavailable(handle.id(), platformPostId, clock.instant()))
				.then();
	}

	private static CollectionRunStatus outcome(Harvest harvest) {
		return harvest.stoppedAtRateLimit() ? CollectionRunStatus.PARTIAL : CollectionRunStatus.COMPLETED;
	}

	/**
	 * Stores and normalizes every payload, recording {@code authorizationId} on those read with the owner's token;
	 * gives the number of Posts normalized, each counted once whether it had Public Data, Private Data or both.
	 */
	private Mono<Integer> store(CollectionRun run, Handle handle, Platform platform, Harvest harvest,
			Long authorizationId) {
		Mono<Void> account = Mono.justOrEmpty(harvest.account())
				.flatMap(payload -> rawPayloads.save(RawPayload.of(run, handle, payload, authorizationId)))
				.flatMap(stored -> normalizer.normalizeHandle(stored, platform))
				.onErrorResume(failure -> {
					log.warn("Could not normalize the account counts of Handle {} in Collection Run {}: {}",
							handle.id(), run.id(), failure.toString());
					return Mono.empty();
				})
				.then();
		Mono<Long> postsNormalized = Flux.fromIterable(harvest.posts())
				.concatMap(payload -> storeAndNormalizePost(run, handle, platform, payload, authorizationId))
				.distinct()
				.count();
		return account.then(postsNormalized).map(Long::intValue);
	}

	/** Gives the Platform's id of the Post once normalized. */
	private Mono<String> storeAndNormalizePost(CollectionRun run, Handle handle, Platform platform,
			HarvestedPayload payload, Long authorizationId) {
		return rawPayloads.save(RawPayload.of(run, handle, payload, authorizationId))
				.flatMap(stored -> normalizer.normalizePost(stored, platform)
						.map(normalized -> payload.platformPostId())
						.onErrorResume(failure -> {
							log.warn("Could not normalize {} Post {} in Collection Run {}: {}", handle.platformKey(),
									payload.platformPostId(), run.id(), failure.toString());
							return Mono.empty();
						}));
	}
}
