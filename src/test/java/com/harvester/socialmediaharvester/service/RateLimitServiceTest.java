package com.harvester.socialmediaharvester.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.harvester.socialmediaharvester.client.Platform;
import com.harvester.socialmediaharvester.client.RateLimitCounter;
import com.harvester.socialmediaharvester.model.CollectionRunKind;
import com.harvester.socialmediaharvester.platform.youtube.YouTubeSettings;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.TestClock;

import reactor.test.StepVerifier;

/**
 * YouTube's units are counted in the app's own ledger, a day at a time from midnight Pacific. Scheduled runs stop
 * short of the reserve; Manual Runs may use it, up to the daily cap.
 */
@AppTest
class RateLimitServiceTest {

	/** 2026-01-01T00:00Z is 2025-12-31 16:00 in Los Angeles (PST, UTC-8); the next Pacific day starts 08:00Z. */
	private static final Instant NEXT_PACIFIC_MIDNIGHT = Instant.parse("2026-01-01T08:00:00Z");

	@Autowired
	RateLimitService rateLimits;

	@Autowired
	PlatformRegistry platforms;

	@Autowired
	YouTubeSettings youTubeSettings;

	@Autowired
	TestClock clock;

	@Test
	void aManualRunMayChargeUpToTheDailyCapAndNoFurther() {
		RateLimitCounter manual = counter(CollectionRunKind.MANUAL);

		charge(manual, cap() - 1, true);
		charge(manual, 1, true);
		charge(manual, 1, false);
	}

	@Test
	void aRefusedChargeCountsNothing() {
		RateLimitCounter manual = counter(CollectionRunKind.MANUAL);
		charge(manual, cap() - 2, true);

		charge(manual, 3, false);

		charge(manual, 2, true);
	}

	@Test
	void aScheduledRunIsRefusedOnceOnlyTheReserveIsLeftWhichManualRunsMayStillUse() {
		charge(counter(CollectionRunKind.SCHEDULED), cap() - reserve(), true);

		charge(counter(CollectionRunKind.SCHEDULED), 1, false);
		charge(counter(CollectionRunKind.MANUAL), reserve(), true);
	}

	@Test
	void theLedgerStartsAgainAtMidnightPacific() {
		charge(counter(CollectionRunKind.MANUAL), cap(), true);
		clock.setInstant(NEXT_PACIFIC_MIDNIGHT.minusSeconds(1));
		charge(counter(CollectionRunKind.SCHEDULED), 1, false);

		clock.setInstant(NEXT_PACIFIC_MIDNIGHT);

		charge(counter(CollectionRunKind.SCHEDULED), cap() - reserve(), true);
	}

	@Test
	void inSummerMidnightPacificIsSevenOClockUtc() {
		clock.setInstant(Instant.parse("2026-07-01T06:59:59Z"));
		charge(counter(CollectionRunKind.MANUAL), cap(), true);

		clock.setInstant(Instant.parse("2026-07-01T07:00:00Z"));

		charge(counter(CollectionRunKind.MANUAL), 1, true);
	}

	@Test
	void theUsageShowsUsedCapAndReserveOfTheCurrentPacificDay() {
		charge(counter(CollectionRunKind.MANUAL), 42, true);

		StepVerifier.create(rateLimits.usageOfAll())
				.assertNext(usage -> {
					assertThat(usage.platformKey()).isEqualTo("youtube");
					assertThat(usage.platformName()).isEqualTo("YouTube");
					assertThat(usage.bucket()).isEqualTo("data-api");
					assertThat(usage.used()).isEqualTo(42);
					assertThat(usage.cap()).isEqualTo(cap());
					assertThat(usage.reserve()).isEqualTo(reserve());
					assertThat(usage.resetsAt()).isEqualTo(NEXT_PACIFIC_MIDNIGHT);
				})
				.assertNext(usage -> {
					assertThat(usage.bucket()).as("the Analytics API's own quota").isEqualTo("analytics-api");
					assertThat(usage.used()).as("a Data API charge is not an Analytics one").isZero();
					assertThat(usage.resetsAt()).isEqualTo(NEXT_PACIFIC_MIDNIGHT);
				})
				.verifyComplete();
	}

	private RateLimitCounter counter(CollectionRunKind kind) {
		Platform youTube = platforms.switchedOn("youtube");
		return rateLimits.counterFor(youTube, kind);
	}

	private static void charge(RateLimitCounter counter, int units, boolean allowed) {
		StepVerifier.create(counter.charge(units)).expectNext(allowed).verifyComplete();
	}

	private int cap() {
		return youTubeSettings.rateLimit().dailyCap();
	}

	private int reserve() {
		return cap() * youTubeSettings.rateLimit().reservePercent() / 100;
	}
}
