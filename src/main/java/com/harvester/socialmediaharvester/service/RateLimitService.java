package com.harvester.socialmediaharvester.service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.harvester.socialmediaharvester.client.Platform;
import com.harvester.socialmediaharvester.client.RateLimitCounter;
import com.harvester.socialmediaharvester.model.CollectionRunKind;
import com.harvester.socialmediaharvester.model.CountedRateLimit;
import com.harvester.socialmediaharvester.model.RateLimitUsage;
import com.harvester.socialmediaharvester.model.ReportedRateLimit;
import com.harvester.socialmediaharvester.model.ReportedUsage;
import com.harvester.socialmediaharvester.repository.RateLimitLedgerRepository;
import com.harvester.socialmediaharvester.repository.ReportedRateLimitRepository;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Holds each Platform's Rate Limit: refuses a charge past the day's limit; scheduled runs stop short of the reserve.
 * A self-reporting Platform (Meta) pauses scheduled runs first, and every run for a while after it refuses a call.
 */
@Service
public class RateLimitService {

	private static final Logger log = LoggerFactory.getLogger(RateLimitService.class);
	private static final RateLimitCounter NOT_COUNTED = units -> Mono.just(true);

	private final RateLimitLedgerRepository ledger;
	private final ReportedRateLimitRepository reported;
	private final PlatformRegistry platforms;
	private final Clock clock;

	public RateLimitService(RateLimitLedgerRepository ledger, ReportedRateLimitRepository reported,
			PlatformRegistry platforms, Clock clock) {
		this.ledger = ledger;
		this.reported = reported;
		this.platforms = platforms;
		this.clock = clock;
	}

	/**
	 * The counter a run of this kind on this Platform charges, each API's Rate Limit on its own; it allows every call
	 * if the Platform's Rate Limit is neither counted nor reported.
	 */
	public RateLimitCounter counterFor(Platform platform, CollectionRunKind kind) {
		RateLimitCounter counted = countedCounterFor(platform, kind);
		return platform.reportedRateLimit()
				.<RateLimitCounter>map(rateLimit -> new ReportedRateLimitCounter(platform.displayName(), rateLimit,
						kind, counted))
				.orElse(counted);
	}

	private RateLimitCounter countedCounterFor(Platform platform, CollectionRunKind kind) {
		List<CountedRateLimit> rateLimits = platform.countedRateLimits();
		if (rateLimits.isEmpty()) {
			return NOT_COUNTED;
		}
		return new RateLimitCounter() {

			@Override
			public Mono<Boolean> charge(int units) {
				return charge(rateLimits.getFirst(), units);
			}

			@Override
			public Mono<Boolean> charge(String api, int units) {
				return charge(rateLimits.stream()
						.filter(rateLimit -> rateLimit.api().equals(api))
						.findFirst()
						.orElseThrow(() -> new IllegalArgumentException(
								platform.key() + " counts no Rate Limit for API " + api)),
						units);
			}

			private Mono<Boolean> charge(CountedRateLimit rateLimit, int units) {
				return Mono.defer(() -> ledger.charge(platform.key(), rateLimit.api(),
						rateLimit.dayOf(clock.instant()), units, rateLimit.limitFor(kind)));
			}
		};
	}

	/**
	 * Whether a run of this kind could charge now: units left under its main API's limit, or limits uncounted;
	 * and the Platform isn't paused, nor its latest reported usage at the kind's threshold.
	 */
	public Mono<Boolean> hasRoom(Platform platform, CollectionRunKind kind) {
		Mono<Boolean> countedRoom = platform.countedRateLimit()
				.map(rateLimit -> Mono.defer(() -> ledger.used(platform.key(), rateLimit.api(),
						rateLimit.dayOf(clock.instant())))
						.map(used -> used < rateLimit.limitFor(kind)))
				.orElseGet(() -> Mono.just(true));
		return platform.reportedRateLimit()
				.map(rateLimit -> reported.find(rateLimit.name())
						.map(state -> state.allowsACall(rateLimit, kind, clock.instant()))
						.flatMap(reportedRoom -> reportedRoom ? countedRoom : Mono.just(false)))
				.orElse(countedRoom);
	}

	/**
	 * When the Platform's Rate Limit next gives room after the moment: its next reset when counted, once a reported
	 * usage is old enough to read again when reported, or at once otherwise.
	 */
	public Instant nextRoomAfter(Platform platform, Instant moment) {
		return platform.countedRateLimit()
				.map(rateLimit -> rateLimit.nextResetAfter(moment))
				.or(() -> platform.reportedRateLimit().map(rateLimit -> moment.plus(rateLimit.recheckAfter())))
				.orElse(moment);
	}

	/** Used, cap and reserve of the current day for every API of every Platform the app counts. */
	public Flux<RateLimitUsage> usageOfAll() {
		return Flux.fromIterable(platforms.withCountedRateLimit())
				.concatMap(platform -> Flux.fromIterable(platform.countedRateLimits())
						.concatMap(rateLimit -> usage(platform, rateLimit)));
	}

	/** Used, cap and reserve of the Platform's current day; empty when the app doesn't count its Rate Limit. */
	public Mono<RateLimitUsage> usageOf(Platform platform) {
		return Mono.justOrEmpty(platform.countedRateLimit()).flatMap(rateLimit -> usage(platform, rateLimit));
	}

	private Mono<RateLimitUsage> usage(Platform platform, CountedRateLimit rateLimit) {
		return Mono.defer(() -> {
			Instant now = clock.instant();
			return ledger.used(platform.key(), rateLimit.api(), rateLimit.dayOf(now))
					.map(used -> new RateLimitUsage(platform.key(), platform.displayName(), rateLimit.api(), used,
							rateLimit.dailyCap(), rateLimit.reserve(), rateLimit.nextResetAfter(now)));
		});
	}

	/**
	 * Refuses a call while the reported Rate Limit is paused or at the kind's threshold; keeps every report passed on.
	 * Platforms naming the same Rate Limit would share its reports and pause; Facebook and Instagram don't (ADR 0022).
	 */
	private final class ReportedRateLimitCounter implements RateLimitCounter {

		private final String platformName;
		private final ReportedRateLimit rateLimit;
		private final CollectionRunKind kind;
		private final RateLimitCounter counted;

		ReportedRateLimitCounter(String platformName, ReportedRateLimit rateLimit, CollectionRunKind kind,
				RateLimitCounter counted) {
			this.platformName = platformName;
			this.rateLimit = rateLimit;
			this.kind = kind;
			this.counted = counted;
		}

		@Override
		public Mono<Boolean> charge(int units) {
			return whenAllowed(() -> counted.charge(units));
		}

		@Override
		public Mono<Boolean> charge(String api, int units) {
			return whenAllowed(() -> counted.charge(api, units));
		}

		/** Charges the wrapped counter only while the Rate Limit isn't paused nor at the run kind's threshold. */
		private Mono<Boolean> whenAllowed(Supplier<Mono<Boolean>> charge) {
			return reported.find(rateLimit.name())
					.flatMap(state -> state.allowsACall(rateLimit, kind, clock.instant()) ? charge.get()
							: Mono.just(false));
		}

		@Override
		public Mono<Void> reportUsage(ReportedUsage usage) {
			return Mono.defer(() -> reported.saveUsage(rateLimit.name(), usage, clock.instant()));
		}

		@Override
		public Mono<Void> reportLimitReached() {
			return Mono.defer(() -> {
				Instant until = clock.instant().plus(rateLimit.pauseWhenReached());
				log.warn("{} refused a call for the {} Rate Limit; every run on it pauses until {}",
						platformName, rateLimit.name(), until);
				return reported.pauseUntil(rateLimit.name(), until);
			});
		}
	}
}
