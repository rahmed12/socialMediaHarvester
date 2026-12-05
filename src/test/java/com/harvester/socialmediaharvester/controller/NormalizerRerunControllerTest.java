package com.harvester.socialmediaharvester.controller;

import static com.harvester.socialmediaharvester.controller.BrandControllerTest.addBrand;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.csrf;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.UnaryOperator;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.client.Platform;
import com.harvester.socialmediaharvester.client.PlatformHarvester;
import com.harvester.socialmediaharvester.client.PlatformLogin;
import com.harvester.socialmediaharvester.client.RateLimitCounter;
import com.harvester.socialmediaharvester.model.DerivedPostFields;
import com.harvester.socialmediaharvester.model.NormalizerMapping;
import com.harvester.socialmediaharvester.model.Retention;
import com.harvester.socialmediaharvester.model.PlatformScheduling;
import com.harvester.socialmediaharvester.model.Role;
import com.harvester.socialmediaharvester.platform.youtube.YouTubePlatform;
import com.harvester.socialmediaharvester.service.PlatformRegistry;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.ManualRuns;
import com.harvester.socialmediaharvester.support.CollectedRows;
import com.harvester.socialmediaharvester.support.PlatformApiStub;
import com.harvester.socialmediaharvester.support.SignIn;
import com.harvester.socialmediaharvester.support.TestClock;

import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import tools.jackson.databind.JsonNode;

/**
 * Re-running the Normalizer over the Raw Payloads that remain (ADR 0003), per Handle or per Platform, after the
 * YouTube mapping changed. The mapping is swapped in this test's context through {@link MappingSwitch}.
 */
@AppTest
class NormalizerRerunControllerTest {

	private static final String TOP_PLAYS = "Xq8VlTnD2aA";
	private static final String NBA_CHANNEL = "UCWJ2lWNubArHWmf3FIHbfcQ";

	@Autowired
	SignIn signIn;

	@Autowired
	ManualRuns manualRuns;

	@Autowired
	PlatformApiStub platformApi;

	@Autowired
	TestClock clock;

	@Autowired
	CollectedRows collectedRows;

	@Autowired
	MappingSwitch mapping;

	@BeforeEach
	void useTheMappingOfTheSettingsFile() {
		mapping.useSettingsFile();
	}

	@Test
	void anAdminsRerunOfAHandleAppliesTheChangedMappingToItsPostsAndSnapshots() {
		long handle = nbaHandle();
		WebTestClient admin = signedInAs(Role.ADMIN);
		queueTheHarvest(UnaryOperator.identity());
		manualRuns.run(admin, handle);
		mapping.change(youTube -> new NormalizerMapping(
				new NormalizerMapping.PostFields(youTube.post().publishedAt(), "/snippet/channelTitle",
						youTube.post().text(), youTube.post().thumbnailUrl(), youTube.post().mediaUrl()),
				new NormalizerMapping.MetricFields(youTube.metrics().views(), "/statistics/viewCount",
						youTube.metrics().comments(), null, null, null, null, null),
				new NormalizerMapping.HandleFields("/statistics/videoCount", youTube.handle().postCount()),
				youTube.privateMetrics()));

		admin.post().uri("/api/handles/{id}/normalizer-reruns", handle).exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.rawPayloads").isEqualTo(4)
				.jsonPath("$.posts").isEqualTo(3)
				.jsonPath("$.metricSnapshots").isEqualTo(3)
				.jsonPath("$.handleSnapshots").isEqualTo(1);

		admin.get().uri("/api/handles/{id}/posts", handle).exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(3)
				.jsonPath("$[0].platformPostId").isEqualTo(TOP_PLAYS)
				.jsonPath("$[0].title").isEqualTo("NBA")
				.jsonPath("$[0].metricSnapshots").isEqualTo(1)
				.jsonPath("$[0].latestMetrics.likes").isEqualTo(1523004)
				.jsonPath("$[0].latestMetrics.views").isEqualTo(1523004);
		admin.get().uri("/api/handles/{id}/runs", handle).exchange()
				.expectBody()
				.jsonPath("$.length()").isEqualTo(1)
				.jsonPath("$[0].followers").isEqualTo(61234);
	}

	@Test
	void eachMetricSnapshotIsRederivedFromItsOwnRawPayloadAndNoneIsAddedOrRemoved() {
		long handle = nbaHandle();
		WebTestClient admin = signedInAs(Role.ADMIN);
		queueTheHarvest(UnaryOperator.identity());
		long firstRun = manualRuns.run(admin, handle).id();
		clock.advance(Duration.ofHours(6));
		queueTheHarvest(videos -> videos.replace("\"viewCount\": \"1523004\"", "\"viewCount\": \"1600000\""));
		long secondRun = manualRuns.run(admin, handle).id();
		mapping.change(youTube -> new NormalizerMapping(youTube.post(),
				new NormalizerMapping.MetricFields(youTube.metrics().views(), "/statistics/viewCount",
						youTube.metrics().comments(), null, null, null, null, null),
				youTube.handle(), youTube.privateMetrics()));

		admin.post().uri("/api/handles/{id}/normalizer-reruns", handle).exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.metricSnapshots").isEqualTo(6);

		StepVerifier.create(collectedRows.metricSnapshotsOfPost(TOP_PLAYS))
				.assertNext(rows -> assertThat(rows).containsExactly(
						"run=" + firstRun + " views=1523004 likes=1523004",
						"run=" + secondRun + " views=1600000 likes=1600000"))
				.verifyComplete();
	}

	@Test
	void eachPostIsRederivedFromItsLatestRawPayload() {
		long handle = nbaHandle();
		WebTestClient admin = signedInAs(Role.ADMIN);
		queueTheHarvest(UnaryOperator.identity());
		manualRuns.run(admin, handle);
		clock.advance(Duration.ofHours(6));
		queueTheHarvest(videos -> videos.replace("Top 10 Plays of the Night", "Top 10 Plays (updated)"));
		manualRuns.run(admin, handle);
		mapping.change(youTube -> new NormalizerMapping(
				new NormalizerMapping.PostFields(youTube.post().publishedAt(), youTube.post().title(),
						"/snippet/title", youTube.post().thumbnailUrl(), youTube.post().mediaUrl()),
				youTube.metrics(), youTube.handle(), youTube.privateMetrics()));

		admin.post().uri("/api/handles/{id}/normalizer-reruns", handle).exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.posts").isEqualTo(3);

		admin.get().uri("/api/handles/{id}/posts", handle).exchange()
				.expectBody()
				.jsonPath("$[0].title").isEqualTo("Top 10 Plays (updated) | December 30, 2025")
				.jsonPath("$[0].text").isEqualTo("Top 10 Plays (updated) | December 30, 2025")
				.jsonPath("$[0].metricSnapshots").isEqualTo(2);
	}

	@Test
	void rerunningTwiceGivesTheSameResult() {
		long handle = nbaHandle();
		WebTestClient admin = signedInAs(Role.ADMIN);
		queueTheHarvest(UnaryOperator.identity());
		manualRuns.run(admin, handle);
		mapping.change(youTube -> new NormalizerMapping(youTube.post(),
				new NormalizerMapping.MetricFields(youTube.metrics().views(), "/statistics/viewCount",
						youTube.metrics().comments(), null, null, null, null, null),
				youTube.handle(), youTube.privateMetrics()));

		admin.post().uri("/api/handles/{id}/normalizer-reruns", handle).exchange().expectStatus().isOk();
		String postsAfterOne = postsTab(admin, handle);
		String runsAfterOne = runsTab(admin, handle);
		// Setup: the snapshots after one rerun, to compare with after the second.
		List<String> snapshotsAfterOne = collectedRows.metricSnapshotsOfPost(TOP_PLAYS).block();
		admin.post().uri("/api/handles/{id}/normalizer-reruns", handle).exchange().expectStatus().isOk();

		assertThat(postsTab(admin, handle)).isEqualTo(postsAfterOne);
		assertThat(runsTab(admin, handle)).isEqualTo(runsAfterOne);
		StepVerifier.create(collectedRows.metricSnapshotsOfPost(TOP_PLAYS))
				.assertNext(rows -> assertThat(rows).isEqualTo(snapshotsAfterOne))
				.verifyComplete();
	}

	@Test
	void aHandleRerunLeavesTheOtherHandlesOfItsPlatformAlone() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long nba = nbaHandle();
		long wnba = wnbaHandle();
		queueTheHarvest(UnaryOperator.identity());
		manualRuns.run(admin, nba);
		queueTheWnbaHarvest();
		manualRuns.run(admin, wnba);
		mapping.change(youTube -> new NormalizerMapping(
				new NormalizerMapping.PostFields(youTube.post().publishedAt(), "/snippet/channelTitle",
						youTube.post().text(), youTube.post().thumbnailUrl(), youTube.post().mediaUrl()),
				youTube.metrics(), youTube.handle(), youTube.privateMetrics()));

		admin.post().uri("/api/handles/{id}/normalizer-reruns", nba).exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.posts").isEqualTo(3);

		admin.get().uri("/api/handles/{id}/posts", nba).exchange()
				.expectBody().jsonPath("$[0].title").isEqualTo("NBA");
		admin.get().uri("/api/handles/{id}/posts", wnba).exchange()
				.expectBody().jsonPath("$[0].title").isEqualTo("Top 10 Plays of the Night | December 30, 2025");
	}

	@Test
	void aPlatformRerunCoversEveryHandleOfThePlatform() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long nba = nbaHandle();
		long wnba = wnbaHandle();
		queueTheHarvest(UnaryOperator.identity());
		manualRuns.run(admin, nba);
		queueTheWnbaHarvest();
		manualRuns.run(admin, wnba);
		mapping.change(youTube -> new NormalizerMapping(
				new NormalizerMapping.PostFields(youTube.post().publishedAt(), "/snippet/channelTitle",
						youTube.post().text(), youTube.post().thumbnailUrl(), youTube.post().mediaUrl()),
				youTube.metrics(), youTube.handle(), youTube.privateMetrics()));

		admin.post().uri("/api/platforms/{key}/normalizer-reruns", "youtube").exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.rawPayloads").isEqualTo(8)
				.jsonPath("$.posts").isEqualTo(6)
				.jsonPath("$.metricSnapshots").isEqualTo(6)
				.jsonPath("$.handleSnapshots").isEqualTo(2);

		admin.get().uri("/api/handles/{id}/posts", nba).exchange()
				.expectBody().jsonPath("$[0].title").isEqualTo("NBA");
		admin.get().uri("/api/handles/{id}/posts", wnba).exchange()
				.expectBody().jsonPath("$[0].title").isEqualTo("NBA");
	}

	@ParameterizedTest
	@EnumSource(value = Role.class, names = { "VIEWER", "OPERATOR" })
	void onlyAdminsMayRerunTheNormalizer(Role role) {
		long handle = nbaHandle();
		WebTestClient member = signedInAs(role);

		member.post().uri("/api/handles/{id}/normalizer-reruns", handle).exchange()
				.expectStatus().isForbidden()
				.expectBody().jsonPath("$.detail").isEqualTo("Not available to your role");
		member.post().uri("/api/platforms/{key}/normalizer-reruns", "youtube").exchange()
				.expectStatus().isForbidden()
				.expectBody().jsonPath("$.detail").isEqualTo("Not available to your role");
	}

	@Test
	void aRerunOfAHandleThatDoesNotExistIsNotFound() {
		signedInAs(Role.ADMIN).post().uri("/api/handles/{id}/normalizer-reruns", 999).exchange()
				.expectStatus().isNotFound();
	}

	@Test
	void aRerunOfAPlatformThatDoesNotExistIsRefused() {
		signedInAs(Role.ADMIN).post().uri("/api/platforms/{key}/normalizer-reruns", "myspace").exchange()
				.expectStatus().isBadRequest()
				.expectBody().jsonPath("$.detail").isEqualTo("There is no Platform with this key");
	}

	private WebTestClient signedInAs(Role role) {
		return signIn.asA(role).mutateWith(csrf());
	}

	private long nbaHandle() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		return HandleControllerTest.addYouTubeHandle(admin, platformApi, addBrand(admin, "NBA"), "@NBA");
	}

	/** A second channel whose videos have their own ids, so its Posts are not the NBA's. */
	private long wnbaHandle() {
		WebTestClient admin = signedInAs(Role.ADMIN);
		long brand = addBrand(admin, "WNBA");
		platformApi.enqueueRecorded("youtube/channels-for-handle-known.json", wnbaChannel());
		Map<?, ?> handle = admin.post().uri("/api/brands/{id}/handles", brand).contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("platform", "youtube", "name", "@WNBA")).exchange()
				.expectStatus().isCreated()
				.expectBody(Map.class).returnResult().getResponseBody();
		return ((Number) handle.get("id")).longValue();
	}

	private void queueTheWnbaHarvest() {
		platformApi.enqueueRecorded("youtube/channels-by-id.json", wnbaChannel());
		platformApi.enqueueRecorded("youtube/playlist-items-page-1.json");
		platformApi.enqueueRecorded("youtube/playlist-items-page-2.json");
		platformApi.enqueueRecorded("youtube/videos.json", videos -> videos.replace("\"id\": \"", "\"id\": \"w"));
	}

	private static UnaryOperator<String> wnbaChannel() {
		return channel -> channel.replace(NBA_CHANNEL, "UCwnbaChannel0000000000a");
	}

	private void queueTheHarvest(UnaryOperator<String> videosEdit) {
		platformApi.enqueueRecorded("youtube/channels-by-id.json");
		platformApi.enqueueRecorded("youtube/playlist-items-page-1.json");
		platformApi.enqueueRecorded("youtube/playlist-items-page-2.json");
		platformApi.enqueueRecorded("youtube/videos.json", videosEdit);
	}

	private static String postsTab(WebTestClient client, long handle) {
		return client.get().uri("/api/handles/{id}/posts", handle).exchange()
				.expectBody(String.class).returnResult().getResponseBody();
	}

	private static String runsTab(WebTestClient client, long handle) {
		return client.get().uri("/api/handles/{id}/runs", handle).exchange()
				.expectBody(String.class).returnResult().getResponseBody();
	}

	/** Swaps the YouTube Normalizer mapping, as a fixed settings file would after a restart. */
	static final class MappingSwitch {

		private final NormalizerMapping settingsFile;
		private final AtomicReference<NormalizerMapping> current = new AtomicReference<>();

		MappingSwitch(NormalizerMapping settingsFile) {
			this.settingsFile = settingsFile;
			this.current.set(settingsFile);
		}

		void useSettingsFile() {
			current.set(settingsFile);
		}

		void change(UnaryOperator<NormalizerMapping> edit) {
			current.set(edit.apply(settingsFile));
		}

		NormalizerMapping current() {
			return current.get();
		}
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class SwitchableMappingConfig {

		@Bean
		MappingSwitch mappingSwitch(YouTubePlatform youTube) {
			return new MappingSwitch(youTube.normalizerMapping());
		}

		@Bean
		@Primary
		PlatformRegistry platformsWithSwitchableMapping(YouTubePlatform youTube, MappingSwitch mapping) {
			return new PlatformRegistry(List.of(new SwitchableMappingPlatform(youTube, mapping)));
		}
	}

	/** YouTube, with the Normalizer mapping the {@link MappingSwitch} holds. */
	private record SwitchableMappingPlatform(Platform youTube, MappingSwitch mapping) implements Platform {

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
		public Optional<PlatformLogin> login() {
			return youTube.login();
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
		public Retention retention() {
			return youTube.retention();
		}

		@Override
		public PlatformScheduling scheduling() {
			return youTube.scheduling();
		}

		@Override
		public NormalizerMapping normalizerMapping() {
			return mapping.current();
		}

		@Override
		public DerivedPostFields derivePostFields(JsonNode postPayload) {
			return youTube.derivePostFields(postPayload);
		}
	}
}
