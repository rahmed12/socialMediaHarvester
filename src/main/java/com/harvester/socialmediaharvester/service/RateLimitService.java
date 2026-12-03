package com.harvester.socialmediaharvester.service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

import org.springframework.stereotype.Service;

import com.harvester.socialmediaharvester.client.Platform;
import com.harvester.socialmediaharvester.client.RateLimitCounter;
import com.harvester.socialmediaharvester.model.CollectionRunKind;
import com.harvester.socialmediaharvester.model.CountedRateLimit;
import com.harvester.socialmediaharvester.model.RateLimitUsage;
import com.harvester.socialmediaharvester.repository.RateLimitLedgerRepository;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * The core's hold on each Platform's Rate Limit: Harvesters charge the ledger through the counter they're given,
 * and a charge that would take the day past the limit is refused. Scheduled runs stop short of the reserve; Manual
 * Runs may use it, up to the daily cap.
 */
@Service
public class RateLimitService {

	private static final RateLimitCounter NOT_COUNTED = units -> Mono.just(true);

	private final RateLimitLedgerRepository ledger;
	private final PlatformRegistry platforms;
	private final Clock clock;

	public RateLimitService(RateLimitLedgerRepository ledger, PlatformRegistry platforms, Clock clock) {
		this.ledger = ledger;
		this.platforms = platforms;
		this.clock = clock;
	}

	/**
	 * The counter a run of this kind on this Platform charges, each quota bucket on its own; it allows every call
	 * if the app doesn't count.
	 */
	public RateLimitCounter counterFor(Platform platform, CollectionRunKind kind) {
		List<CountedRateLimit> buckets = platform.countedRateLimits();
		if (buckets.isEmpty()) {
			return NOT_COUNTED;
		}
		return new RateLimitCounter() {

			@Override
			public Mono<Boolean> charge(int units) {
				return charge(buckets.getFirst(), units);
			}

			@Override
			public Mono<Boolean> charge(String bucket, int units) {
				return charge(buckets.stream()
						.filter(rateLimit -> rateLimit.bucket().equals(bucket))
						.findFirst()
						.orElseThrow(() -> new IllegalArgumentException(
								platform.key() + " counts no quota bucket " + bucket)),
						units);
			}

			private Mono<Boolean> charge(CountedRateLimit rateLimit, int units) {
				return Mono.defer(() -> ledger.charge(platform.key(), rateLimit.bucket(),
						rateLimit.dayOf(clock.instant()), units, rateLimit.limitFor(kind)));
			}
		};
	}

	/**
	 * Whether a run of this kind on this Platform could charge anything now: the day has units left below the limit
	 * of its main quota bucket, or the app doesn't count the Platform's Rate Limit.
	 */
	public Mono<Boolean> hasRoom(Platform platform, CollectionRunKind kind) {
		return platform.countedRateLimit()
				.map(rateLimit -> Mono.defer(() -> ledger.used(platform.key(), rateLimit.bucket(),
						rateLimit.dayOf(clock.instant())))
						.map(used -> used < rateLimit.limitFor(kind)))
				.orElseGet(() -> Mono.just(true));
	}

	/** When the Platform's Rate Limit next gives room after the moment: its next reset, or at once if not counted. */
	public Instant nextRoomAfter(Platform platform, Instant moment) {
		return platform.countedRateLimit().map(rateLimit -> rateLimit.nextResetAfter(moment)).orElse(moment);
	}

	/** Used, cap and reserve of the current day for every quota bucket of every Platform the app counts. */
	public Flux<RateLimitUsage> usageOfAll() {
		return Flux.fromIterable(platforms.withCountedRateLimit())
				.concatMap(platform -> Flux.fromIterable(platform.countedRateLimits())
						.concatMap(rateLimit -> usage(platform, rateLimit)));
	}

	private Mono<RateLimitUsage> usage(Platform platform, CountedRateLimit rateLimit) {
		return Mono.defer(() -> {
			Instant now = clock.instant();
			return ledger.used(platform.key(), rateLimit.bucket(), rateLimit.dayOf(now))
					.map(used -> new RateLimitUsage(platform.key(), platform.displayName(), rateLimit.bucket(), used,
							rateLimit.dailyCap(), rateLimit.reserve(), rateLimit.nextResetAfter(now)));
		});
	}
}
