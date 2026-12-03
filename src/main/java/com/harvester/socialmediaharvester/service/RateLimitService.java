package com.harvester.socialmediaharvester.service;

import java.time.Clock;
import java.time.Instant;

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
	 * The counter a run of this kind on this Platform charges; it allows every call if the Platform's Rate Limit is
	 * neither counted nor reported.
	 */
	public RateLimitCounter counterFor(Platform platform, CollectionRunKind kind) {
		RateLimitCounter counted = platform.countedRateLimit()
				.<RateLimitCounter>map(rateLimit -> units -> Mono.defer(() -> ledger.charge(platform.key(),
						rateLimit.bucket(), rateLimit.dayOf(clock.instant()), units, rateLimit.limitFor(kind))))
				.orElse(NOT_COUNTED);
		return platform.reportedRateLimit()
				.<RateLimitCounter>map(rateLimit -> new ReportedRateLimitCounter(platform.key(), rateLimit, kind,
						counted))
				.orElse(counted);
	}

	/**
	 * Whether a run of this kind on this Platform could charge anything now: the day has units left below its limit,
	 * or the app doesn't count the Platform's Rate Limit; and the Platform isn't paused, nor its latest reported
	 * usage at the kind's threshold.
	 */
	public Mono<Boolean> hasRoom(Platform platform, CollectionRunKind kind) {
		Mono<Boolean> countedRoom = platform.countedRateLimit()
				.map(rateLimit -> Mono.defer(() -> ledger.used(platform.key(), rateLimit.bucket(),
						rateLimit.dayOf(clock.instant())))
						.map(used -> used < rateLimit.limitFor(kind)))
				.orElseGet(() -> Mono.just(true));
		return platform.reportedRateLimit()
				.map(rateLimit -> reported.find(platform.key())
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

	/** Used, cap and reserve of the current day for every Platform whose Rate Limit the app counts. */
	public Flux<RateLimitUsage> usageOfAll() {
		return Flux.fromIterable(platforms.withCountedRateLimit())
				.concatMap(platform -> usage(platform, platform.countedRateLimit().orElseThrow()));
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
	 * Refuses a call while the Platform is paused, or while its last report is at the kind's threshold, before
	 * charging {@code counted}; keeps every report the Harvester passes on.
	 */
	private final class ReportedRateLimitCounter implements RateLimitCounter {

		private final String platformKey;
		private final ReportedRateLimit rateLimit;
		private final CollectionRunKind kind;
		private final RateLimitCounter counted;

		ReportedRateLimitCounter(String platformKey, ReportedRateLimit rateLimit, CollectionRunKind kind,
				RateLimitCounter counted) {
			this.platformKey = platformKey;
			this.rateLimit = rateLimit;
			this.kind = kind;
			this.counted = counted;
		}

		@Override
		public Mono<Boolean> charge(int units) {
			return reported.find(platformKey)
					.flatMap(state -> state.allowsACall(rateLimit, kind, clock.instant()) ? counted.charge(units)
							: Mono.just(false));
		}

		@Override
		public Mono<Void> reportUsage(ReportedUsage usage) {
			return Mono.defer(() -> reported.saveUsage(platformKey, usage, clock.instant()));
		}

		@Override
		public Mono<Void> reportLimitReached() {
			return Mono.defer(() -> {
				Instant until = clock.instant().plus(rateLimit.pauseWhenReached());
				log.warn("{} refused a call for its Rate Limit; every run on it pauses until {}", platformKey, until);
				return reported.pauseUntil(platformKey, until);
			});
		}
	}
}
