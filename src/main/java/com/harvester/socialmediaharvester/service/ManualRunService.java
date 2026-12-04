package com.harvester.socialmediaharvester.service;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import com.harvester.socialmediaharvester.client.Platform;
import com.harvester.socialmediaharvester.exception.BrandNotFoundException;
import com.harvester.socialmediaharvester.exception.HandleNotFoundException;
import com.harvester.socialmediaharvester.exception.HandleStoppedException;
import com.harvester.socialmediaharvester.exception.InvalidManualRunScopeException;
import com.harvester.socialmediaharvester.model.CollectionRun;
import com.harvester.socialmediaharvester.model.Handle;
import com.harvester.socialmediaharvester.model.ManualRunEstimate;
import com.harvester.socialmediaharvester.model.ManualRunScope;
import com.harvester.socialmediaharvester.model.RateLimitUsage;
import com.harvester.socialmediaharvester.model.RunCost;
import com.harvester.socialmediaharvester.repository.BrandRepository;
import com.harvester.socialmediaharvester.repository.CollectionRunQueueRepository;
import com.harvester.socialmediaharvester.repository.HandleRepository;
import com.harvester.socialmediaharvester.repository.RunCostRepository;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Manual Runs (GLOSSARY.md): each active Handle in the scope gets its own Collection Run, queued due now. The queue
 * claims Manual Runs ahead of scheduled runs and lets them use the reserve. A Manual Run never touches a Collection
 * Schedule, and its Tracking Window Override never changes the Handle's own Tracking Window.
 */
@Service
public class ManualRunService {

	private final HandleRepository handles;
	private final BrandRepository brands;
	private final CollectionRunQueueRepository queue;
	private final RunCostRepository runCosts;
	private final PlatformRegistry platforms;
	private final RateLimitService rateLimits;
	private final Clock clock;

	public ManualRunService(HandleRepository handles, BrandRepository brands, CollectionRunQueueRepository queue,
			RunCostRepository runCosts, PlatformRegistry platforms, RateLimitService rateLimits, Clock clock) {
		this.handles = handles;
		this.brands = brands;
		this.queue = queue;
		this.runCosts = runCosts;
		this.platforms = platforms;
		this.rateLimits = rateLimits;
		this.clock = clock;
	}

	/**
	 * Queues a Manual Run for each Handle in the scope and emits them; a Handle that already has a Manual Run
	 * waiting keeps it, and that one is emitted. Fails with {@link HandleNotFoundException},
	 * {@link HandleStoppedException} for one Stopped Handle, {@link BrandNotFoundException},
	 * {@code UnknownPlatformException} or {@code PlatformSwitchedOffException}, or with
	 * {@link InvalidManualRunScopeException} when the request names no scope or more than one (see
	 * {@link #scopeOf}).
	 */
	public Flux<CollectionRun> start(Long handleId, Long brandId, String platformKey, Integer overrideDays) {
		return Mono.fromCallable(() -> scopeOf(handleId, brandId, platformKey))
				.flatMapMany(scope -> start(scope, overrideDays));
	}

	/**
	 * What a Manual Run on the scope is expected to cost, and how much room the Rate Limit has left for it, per
	 * Platform. Fails as {@link #start} does.
	 */
	public Flux<ManualRunEstimate> estimate(Long handleId, Long brandId, String platformKey, Integer overrideDays) {
		return Mono.fromCallable(() -> scopeOf(handleId, brandId, platformKey))
				.flatMapMany(scope -> estimate(scope, overrideDays));
	}

	/**
	 * The one scope the request names: {@code handleId} alone; {@code brandId} with a Platform (one Brand on one
	 * Platform); {@code brandId} alone (one Brand on all its Platforms); a Platform alone (a whole Platform). A blank
	 * Platform key counts as none.
	 */
	private static ManualRunScope scopeOf(Long handleId, Long brandId, String platformKey) {
		boolean platformGiven = platformKey != null && !platformKey.isBlank();
		if (handleId != null && brandId == null && !platformGiven) {
			return new ManualRunScope.OneHandle(handleId);
		}
		if (handleId == null && brandId != null) {
			return platformGiven ? new ManualRunScope.BrandOnPlatform(brandId, platformKey)
					: new ManualRunScope.WholeBrand(brandId);
		}
		if (handleId == null && platformGiven) {
			return new ManualRunScope.WholePlatform(platformKey);
		}
		throw new InvalidManualRunScopeException();
	}

	private Flux<CollectionRun> start(ManualRunScope scope, Integer overrideDays) {
		return handlesIn(scope).concatMap(handle -> queue.queueManual(handle.id(), overrideDays,
				platforms.switchedOn(handle.platformKey()).defaultTrackingWindowDays(), clock.instant()));
	}

	private Flux<ManualRunEstimate> estimate(ManualRunScope scope, Integer overrideDays) {
		return handlesIn(scope).collectList().flatMapMany(inScope -> {
			Map<String, List<Handle>> byPlatform = inScope.stream()
					.collect(Collectors.groupingBy(Handle::platformKey));
			Set<Long> handleIds = inScope.stream().map(Handle::id).collect(Collectors.toSet());
			return runCosts.latestCompleted(handleIds)
					.collectMap(RunCost::handleId)
					.flatMapMany(lastCosts -> Flux.fromIterable(byPlatform.entrySet())
							.concatMap(platformHandles -> estimateOn(platforms.switchedOn(platformHandles.getKey()),
									platformHandles.getValue(), lastCosts, overrideDays)));
		});
	}

	private Mono<ManualRunEstimate> estimateOn(Platform platform, List<Handle> inScope, Map<Long, RunCost> lastCosts,
			Integer overrideDays) {
		Mono<Optional<Double>> platformAverage = runCosts.averageCostPerDay(platform.key())
				.map(Optional::of)
				.defaultIfEmpty(Optional.empty());
		Mono<Optional<RateLimitUsage>> usage = rateLimits.usageOf(platform)
				.map(Optional::of)
				.defaultIfEmpty(Optional.empty());
		return Mono.zip(platformAverage, usage).map(found -> {
			int expectedCost = 0;
			int withoutEstimate = 0;
			for (Handle handle : inScope) {
				int days = overrideDays != null ? overrideDays
						: handle.trackingWindowOr(platform.defaultTrackingWindowDays());
				Optional<Double> costPerDay = Optional.ofNullable(lastCosts.get(handle.id()))
						.map(RunCost::costPerDay)
						.or(found::getT1);
				if (costPerDay.isPresent()) {
					expectedCost += (int) Math.ceil(costPerDay.get() * days);
				}
				else {
					withoutEstimate++;
				}
			}
			Optional<RateLimitUsage> today = found.getT2();
			return new ManualRunEstimate(platform.key(), inScope.size(), expectedCost, withoutEstimate,
					today.map(RateLimitUsage::remainingReserve).orElse(null),
					today.map(RateLimitUsage::remainingForManualRuns).orElse(null));
		});
	}

	private Flux<Handle> handlesIn(ManualRunScope scope) {
		return switch (scope) {
			case ManualRunScope.OneHandle one -> handles.findNotRemoved(one.handleId())
					.switchIfEmpty(Mono.error(HandleNotFoundException::new))
					.filter(handle -> !handle.isStopped())
					.switchIfEmpty(Mono.error(HandleStoppedException::new))
					.flatMap(handle -> Mono.fromSupplier(() -> platforms.switchedOn(handle.platformKey()))
							.thenReturn(handle))
					.flux();
			case ManualRunScope.BrandOnPlatform brandOnPlatform -> findBrand(brandOnPlatform.brandId())
					.then(Mono.fromSupplier(() -> platforms.switchedOn(brandOnPlatform.platformKey())))
					.thenMany(handles.findActiveOfBrandOnPlatform(brandOnPlatform.brandId(),
							brandOnPlatform.platformKey()));
			case ManualRunScope.WholeBrand brand -> findBrand(brand.brandId())
					.thenMany(handles.findActiveOfBrand(brand.brandId()))
					.filter(this::onSwitchedOnPlatform);
			case ManualRunScope.WholePlatform platform -> Mono.fromSupplier(
					() -> platforms.switchedOn(platform.platformKey()))
					.thenMany(handles.findActiveOnPlatform(platform.platformKey()));
		};
	}

	private Mono<Void> findBrand(long brandId) {
		return brands.findNotRemoved(brandId).switchIfEmpty(Mono.error(BrandNotFoundException::new)).then();
	}

	private boolean onSwitchedOnPlatform(Handle handle) {
		return platforms.findSwitchedOn(handle.platformKey()).isPresent();
	}
}
