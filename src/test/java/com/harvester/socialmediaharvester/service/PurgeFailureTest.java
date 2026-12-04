package com.harvester.socialmediaharvester.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.LocalTime;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import com.harvester.socialmediaharvester.client.Platform;
import com.harvester.socialmediaharvester.client.PlatformHarvester;
import com.harvester.socialmediaharvester.client.RateLimitCounter;
import com.harvester.socialmediaharvester.model.CollectionSchedule;
import com.harvester.socialmediaharvester.model.DayRule;
import com.harvester.socialmediaharvester.model.DerivedPostFields;
import com.harvester.socialmediaharvester.model.NormalizerMapping;
import com.harvester.socialmediaharvester.model.PlatformScheduling;
import com.harvester.socialmediaharvester.model.PurgeRunStatus;
import com.harvester.socialmediaharvester.model.Retention;
import com.harvester.socialmediaharvester.model.Role;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.SignIn;
import com.harvester.socialmediaharvester.support.TestClock;

import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import tools.jackson.databind.JsonNode;

/** A purge that fails is recorded as Failed, for the alerts module, and its due time is not retried. */
@AppTest
class PurgeFailureTest {

	@Autowired
	PurgeService purges;

	@Autowired
	SignIn signIn;

	@Autowired
	TestClock clock;

	@Test
	void aFailingPurgeIsRecordedAsFailedWithTheKindOfError() {
		StepVerifier.create(purges.runIfDue())
				.assertNext(run -> {
					assertThat(run.status()).isEqualTo(PurgeRunStatus.FAILED);
					assertThat(run.failure()).isEqualTo("IllegalStateException");
					assertThat(run.endedAt()).isEqualTo(TestClock.START);
				})
				.verifyComplete();

		clock.advance(Duration.ofHours(1));
		StepVerifier.create(purges.runIfDue()).verifyComplete();

		signIn.asA(Role.ADMIN).get().uri("/api/purges").exchange()
				.expectBody()
				.jsonPath("$.lastPurge.status").isEqualTo("FAILED")
				.jsonPath("$.lastPurge.failure").isEqualTo("IllegalStateException")
				.jsonPath("$.recentRuns.length()").isEqualTo(1);
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class APlatformWhoseRetentionCannotBeRead {

		@Bean
		@Primary
		PlatformRegistry platformsWithABrokenRetention() {
			return new PlatformRegistry(List.of(new BrokenRetentionPlatform()));
		}
	}

	private record BrokenRetentionPlatform() implements Platform {

		@Override
		public String key() {
			return "broken";
		}

		@Override
		public String displayName() {
			return "Broken";
		}

		@Override
		public boolean enabled() {
			return true;
		}

		@Override
		public Mono<String> lookUpAccountId(String handleName, RateLimitCounter rateLimit) {
			return Mono.empty();
		}

		@Override
		public PlatformHarvester harvester() {
			return (request, rateLimit) -> Mono.empty();
		}

		@Override
		public int defaultTrackingWindowDays() {
			return 14;
		}

		@Override
		public Retention retention() {
			throw new IllegalStateException("No retention settings");
		}

		@Override
		public PlatformScheduling scheduling() {
			return new PlatformScheduling(new CollectionSchedule(List.of(LocalTime.NOON), new DayRule.EveryDay()),
					null, Duration.ofMinutes(10));
		}

		@Override
		public NormalizerMapping normalizerMapping() {
			return new NormalizerMapping(null, null, null, null);
		}

		@Override
		public DerivedPostFields derivePostFields(JsonNode postPayload) {
			return null;
		}
	}
}
