package com.harvester.socialmediaharvester.service;

import java.time.Clock;
import java.time.Instant;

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

	/** The counter a run of this kind on this Platform charges; it allows every call if the app doesn't count. */
	public RateLimitCounter counterFor(Platform platform, CollectionRunKind kind) {
		return platform.countedRateLimit()
				.<RateLimitCounter>map(rateLimit -> units -> Mono.defer(() -> ledger.charge(platform.key(),
						rateLimit.bucket(), rateLimit.dayOf(clock.instant()), units, rateLimit.limitFor(kind))))
				.orElse(NOT_COUNTED);
	}

	/**
	 * Whether a run of this kind on this Platform could charge anything now: the day has units left below its limit,
	 * or the app doesn't count the Platform's Rate Limit.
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

	/** Used, cap and reserve of the current day for every Platform whose Rate Limit the app counts. */
	public Flux<RateLimitUsage> usageOfAll() {
		return Flux.fromIterable(platforms.withCountedRateLimit())
				.concatMap(platform -> usage(platform, platform.countedRateLimit().orElseThrow()));
	}

	/** Used, cap and reserve of the Platform's current day; empty when the app doesn't count its Rate Limit. */
	public Mono<RateLimitUsage> usageOf(Platform platform) {
		return Mono.justOrEmpty(platform.countedRateLimit()).flatMap(rateLimit -> usage(platform, rateLimit));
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
