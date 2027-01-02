package com.harvester.socialmediaharvester.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.harvester.socialmediaharvester.client.Platform;
import com.harvester.socialmediaharvester.client.PlatformHarvester;
import com.harvester.socialmediaharvester.client.RateLimitCounter;
import com.harvester.socialmediaharvester.model.CollectionRunKind;
import com.harvester.socialmediaharvester.model.CountedRateLimit;
import com.harvester.socialmediaharvester.model.DerivedPostFields;
import com.harvester.socialmediaharvester.model.NormalizerMapping;
import com.harvester.socialmediaharvester.model.PlatformScheduling;
import com.harvester.socialmediaharvester.model.ReportedRateLimit;
import com.harvester.socialmediaharvester.model.ReportedUsage;
import com.harvester.socialmediaharvester.model.Retention;
import com.harvester.socialmediaharvester.platform.facebook.FacebookSettings;
import com.harvester.socialmediaharvester.platform.instagram.InstagramSettings;
import com.harvester.socialmediaharvester.platform.youtube.YouTubeSettings;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.TestClock;

import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import tools.jackson.databind.JsonNode;

/**
 * YouTube's units are counted in our ledger per day from midnight Pacific; scheduled runs stop short of the reserve.
 * Instagram and Facebook each report their own (ADR 0022): scheduled runs pause first, all of one after a refusal.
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
	InstagramSettings instagramSettings;

	@Autowired
	FacebookSettings facebookSettings;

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
					assertThat(usage.api()).isEqualTo("data-api");
					assertThat(usage.used()).isEqualTo(42);
					assertThat(usage.cap()).isEqualTo(cap());
					assertThat(usage.reserve()).isEqualTo(reserve());
					assertThat(usage.resetsAt()).isEqualTo(NEXT_PACIFIC_MIDNIGHT);
				})
				.assertNext(usage -> {
					assertThat(usage.api()).as("the Analytics API's own quota").isEqualTo("analytics-api");
					assertThat(usage.used()).as("a Data API charge is not an Analytics one").isZero();
					assertThat(usage.resetsAt()).isEqualTo(NEXT_PACIFIC_MIDNIGHT);
				})
				.verifyComplete();
	}

	@Test
	void aScheduledRunPausesAtTheScheduledThresholdWhileAManualRunGoesOnUntilItsOwn() {
		int scheduledThreshold = instagramSettings.rateLimit().scheduledPausePercent();
		int manualThreshold = instagramSettings.rateLimit().manualPausePercent();
		report(scheduledThreshold - 1);
		charge(instagram(CollectionRunKind.SCHEDULED), 1, true);

		report(scheduledThreshold);
		charge(instagram(CollectionRunKind.SCHEDULED), 1, false);
		charge(instagram(CollectionRunKind.MANUAL), 1, true);

		report(manualThreshold);
		charge(instagram(CollectionRunKind.MANUAL), 1, false);
	}

	@Test
	void theHighestReportedShareDecides() {
		StepVerifier.create(instagram(CollectionRunKind.MANUAL).reportUsage(new ReportedUsage(
				instagramSettings.rateLimit().manualPausePercent(), 10, 10))).verifyComplete();

		charge(instagram(CollectionRunKind.MANUAL), 1, false);
	}

	@Test
	void aReportOlderThanTheRecheckTimeLetsACallThroughToReadTheShareAgain() {
		report(100);
		clock.setInstant(clock.instant().plus(instagramSettings.rateLimit().recheckAfter()).minusSeconds(1));
		charge(instagram(CollectionRunKind.MANUAL), 1, false);

		clock.setInstant(clock.instant().plusSeconds(1));

		charge(instagram(CollectionRunKind.SCHEDULED), 1, true);
	}

	@Test
	void aRateLimitRefusalPausesEveryRunOnThePlatformForTheSetTime() {
		report(1);
		StepVerifier.create(instagram(CollectionRunKind.SCHEDULED).reportLimitReached()).verifyComplete();
		clock.setInstant(clock.instant().plus(instagramSettings.rateLimit().pauseWhenReached()).minusSeconds(1));
		charge(instagram(CollectionRunKind.MANUAL), 1, false);

		clock.setInstant(clock.instant().plusSeconds(1));

		charge(instagram(CollectionRunKind.MANUAL), 1, true);
		charge(counter(CollectionRunKind.MANUAL), 1, true);
	}

	@Test
	void instagramReachingItsRateLimitLeavesFacebooksRunsGoingAndTheReverse() {
		StepVerifier.create(instagram(CollectionRunKind.SCHEDULED).reportLimitReached()).verifyComplete();

		charge(instagram(CollectionRunKind.MANUAL), 1, false);
		charge(facebook(CollectionRunKind.SCHEDULED), 1, true);

		clock.setInstant(clock.instant().plus(instagramSettings.rateLimit().pauseWhenReached()));
		StepVerifier.create(facebook(CollectionRunKind.SCHEDULED).reportLimitReached()).verifyComplete();

		charge(facebook(CollectionRunKind.MANUAL), 1, false);
		charge(instagram(CollectionRunKind.SCHEDULED), 1, true);
	}

	@Test
	void highUsageReportedOnAFacebookPageLeavesInstagramGoing() {
		StepVerifier.create(facebook(CollectionRunKind.SCHEDULED).reportUsage(
				new ReportedUsage(0, 0, facebookSettings.rateLimit().manualPausePercent()))).verifyComplete();

		charge(facebook(CollectionRunKind.MANUAL), 1, false);
		charge(instagram(CollectionRunKind.SCHEDULED), 1, true);
	}

	@Test
	void highUsageReportedToInstagramLeavesFacebookGoing() {
		report(instagramSettings.rateLimit().manualPausePercent());

		charge(instagram(CollectionRunKind.MANUAL), 1, false);
		charge(facebook(CollectionRunKind.SCHEDULED), 1, true);
	}

	@Test
	void theSchedulerFindsNoRoomForScheduledInstagramRunsAtTheScheduledThresholdNorWhilePaused() {
		Platform instagram = platforms.switchedOn("instagram");
		report(instagramSettings.rateLimit().scheduledPausePercent());

		StepVerifier.create(rateLimits.hasRoom(instagram, CollectionRunKind.SCHEDULED)).expectNext(false)
				.verifyComplete();
		StepVerifier.create(rateLimits.hasRoom(instagram, CollectionRunKind.MANUAL)).expectNext(true)
				.verifyComplete();

		StepVerifier.create(instagram(CollectionRunKind.SCHEDULED).reportLimitReached()).verifyComplete();

		StepVerifier.create(rateLimits.hasRoom(instagram, CollectionRunKind.MANUAL)).expectNext(false)
				.verifyComplete();
	}

	@Test
	void aReportedPauseAlsoStopsChargesToAnotherApiWhichGoThroughToTheLedgerOtherwise() {
		Platform countedAndReported = new CountedAndReported(platforms.switchedOn("youtube"),
				instagramSettings.rateLimit());
		RateLimitCounter scheduled = rateLimits.counterFor(countedAndReported, CollectionRunKind.SCHEDULED);
		StepVerifier.create(scheduled.reportUsage(
				new ReportedUsage(0, instagramSettings.rateLimit().scheduledPausePercent(), 0))).verifyComplete();

		StepVerifier.create(scheduled.charge("analytics-api", 5)).expectNext(false).verifyComplete();
		StepVerifier.create(rateLimits.counterFor(countedAndReported, CollectionRunKind.MANUAL)
				.charge("analytics-api", 3)).expectNext(true).verifyComplete();

		StepVerifier.create(rateLimits.usageOfAll().filter(usage -> usage.api().equals("analytics-api")))
				.assertNext(usage -> assertThat(usage.used()).as("only the Manual charge reached the ledger")
						.isEqualTo(3))
				.verifyComplete();
	}

	private RateLimitCounter facebook(CollectionRunKind kind) {
		return rateLimits.counterFor(platforms.switchedOn("facebook"), kind);
	}

	private RateLimitCounter instagram(CollectionRunKind kind) {
		return rateLimits.counterFor(platforms.switchedOn("instagram"), kind);
	}

	/** Meta's {@code X-App-Usage} with {@code total_time} at this share and the others lower. */
	private void report(int totalTimePercent) {
		StepVerifier.create(instagram(CollectionRunKind.SCHEDULED)
				.reportUsage(new ReportedUsage(0, totalTimePercent, 0))).verifyComplete();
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

	/** YouTube with its counted Rate Limits, one per API, which also reports its usage the way Instagram does. */
	private record CountedAndReported(Platform youTube, ReportedRateLimit reported) implements Platform {

		@Override
		public String key() {
			return youTube.key();
		}

		@Override
		public String displayName() {
			return youTube.displayName();
		}

		@Override
		public boolean enabled() {
			return youTube.enabled();
		}

		@Override
		public Mono<String> lookUpAccountId(String handleName, RateLimitCounter rateLimit) {
			return youTube.lookUpAccountId(handleName, rateLimit);
		}

		@Override
		public Optional<CountedRateLimit> countedRateLimit() {
			return youTube.countedRateLimit();
		}

		@Override
		public List<CountedRateLimit> countedRateLimits() {
			return youTube.countedRateLimits();
		}

		@Override
		public Optional<ReportedRateLimit> reportedRateLimit() {
			return Optional.of(reported);
		}

		@Override
		public PlatformHarvester harvester() {
			return youTube.harvester();
		}

		@Override
		public int defaultTrackingWindowDays() {
			return youTube.defaultTrackingWindowDays();
		}

		@Override
		public PlatformScheduling scheduling() {
			return youTube.scheduling();
		}

		@Override
		public Retention retention() {
			return youTube.retention();
		}

		@Override
		public NormalizerMapping normalizerMapping() {
			return youTube.normalizerMapping();
		}

		@Override
		public DerivedPostFields derivePostFields(JsonNode postPayload) {
			return youTube.derivePostFields(postPayload);
		}
	}
}
