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
 * The core's hold on each Platform's Rate Limit: Harvesters charge the ledger through the counter they're given,
 * and a charge that would take the day past the limit is refused. Scheduled runs stop short of the reserve; Manual
 * Runs may use it, up to the daily cap. A Platform that reports its own usage instead (Meta) pauses scheduled runs
 * at a lower reported share than Manual Runs, and every run for a while after it refused a call for its Rate Limit.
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
	 * The counter a run of this kind on this Platform charges, each quota bucket on its own; it allows every call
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
	 * of its main quota bucket, or the app doesn't count the Platform's Rate Limit; and the Platform isn't paused,
	 * nor its latest reported usage at the kind's threshold.
	 */
	public Mono<Boolean> hasRoom(Platform platform, CollectionRunKind kind) {
		Mono<Boolean> countedRoom = platform.countedRateLimit()
				.map(rateLimit -> Mono.defer(() -> ledger.used(platform.key(), rateLimit.bucket(),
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

	/** Used, cap and reserve of the current day for every quota bucket of every Platform the app counts. */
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
			return ledger.used(platform.key(), rateLimit.bucket(), rateLimit.dayOf(now))
					.map(used -> new RateLimitUsage(platform.key(), platform.displayName(), rateLimit.bucket(), used,
							rateLimit.dailyCap(), rateLimit.reserve(), rateLimit.nextResetAfter(now)));
		});
	}

	/**
	 * Refuses a call while the Platform's reported Rate Limit is paused, or while its last report is at the kind's
	 * threshold, before charging {@code counted}; keeps every report the Harvester passes on. Every Platform naming
	 * the same Rate Limit (Meta's) shares its reports and its pause.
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
		public Mono<Boolean> charge(String bucket, int units) {
			return whenAllowed(() -> counted.charge(bucket, units));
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
