package com.harvester.socialmediaharvester.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.harvester.socialmediaharvester.client.Platform;
import com.harvester.socialmediaharvester.exception.PlatformSwitchedOffException;
import com.harvester.socialmediaharvester.exception.UnknownPlatformException;
import com.harvester.socialmediaharvester.model.PlatformDescription;

import reactor.core.publisher.Mono;

/** Platforms are found by their string key, and one switched off in its settings file is refused. */
class PlatformRegistryTest {

	private record FakePlatform(String key, String displayName, boolean enabled) implements Platform {

		@Override
		public Mono<String> lookUpAccountId(String handleName) {
			return Mono.empty();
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
