package com.harvester.socialmediaharvester.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.LocalTime;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.harvester.socialmediaharvester.client.Platform;
import com.harvester.socialmediaharvester.client.PlatformHarvester;
import com.harvester.socialmediaharvester.client.RateLimitCounter;
import com.harvester.socialmediaharvester.exception.PlatformSwitchedOffException;
import com.harvester.socialmediaharvester.exception.UnknownPlatformException;
import com.harvester.socialmediaharvester.model.CollectionSchedule;
import com.harvester.socialmediaharvester.model.DayRule;
import com.harvester.socialmediaharvester.model.DerivedPostFields;
import com.harvester.socialmediaharvester.model.NormalizerMapping;
import com.harvester.socialmediaharvester.model.Retention;
import com.harvester.socialmediaharvester.model.PlatformDescription;
import com.harvester.socialmediaharvester.model.PlatformScheduling;
import com.harvester.socialmediaharvester.model.PostType;

import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;

/** Platforms are found by their string key, and one switched off in its settings file is refused. */
class PlatformRegistryTest {

	private record FakePlatform(String key, String displayName, boolean enabled) implements Platform {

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
			return new Retention(30, 730, null, false, 30);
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
			return new DerivedPostFields(PostType.UNKNOWN, null, null, null);
		}
	}

	private final Platform tikTok = new FakePlatform("tiktok", "TikTok", true);
	private final Platform facebook = new FakePlatform("facebook", "Facebook", false);
	private final PlatformRegistry registry = new PlatformRegistry(List.of(tikTok, facebook));

	@Test
	void findsASwitchedOnPlatformByItsKey() {
		assertThat(registry.switchedOn("tiktok")).isSameAs(tikTok);
	}

	@Test
	void refusesAPlatformSwitchedOff() {
		assertThatThrownBy(() -> registry.switchedOn("facebook"))
				.isInstanceOfSatisfying(PlatformSwitchedOffException.class,
						failure -> assertThat(failure.platformName()).isEqualTo("Facebook"));
	}

	@Test
	void refusesAKeyNoPlatformHas() {
		assertThatThrownBy(() -> registry.switchedOn("myspace")).isInstanceOf(UnknownPlatformException.class);
	}

	@Test
	void describesEveryPlatformByName() {
		assertThat(registry.describeAll()).containsExactly(
				new PlatformDescription("facebook", "Facebook", false),
				new PlatformDescription("tiktok", "TikTok", true));
		assertThat(registry.displayName("tiktok")).isEqualTo("TikTok");
		assertThat(registry.displayName("gone")).isEqualTo("gone");
	}
}
