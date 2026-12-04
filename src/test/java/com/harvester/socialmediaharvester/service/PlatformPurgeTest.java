package com.harvester.socialmediaharvester.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.csrf;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.model.Role;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.CollectedRows;
import com.harvester.socialmediaharvester.support.ManualRuns;
import com.harvester.socialmediaharvester.support.PlatformApiStub;
import com.harvester.socialmediaharvester.support.SignIn;
import com.harvester.socialmediaharvester.support.TestClock;

import reactor.test.StepVerifier;

/**
 * A whole-Platform purge (GLOSSARY): an Admin asks for it by typing the Platform's name, and the next daily purge
 * (ADR 0009) deletes everything collected from that Platform in batches, leaving other Platforms alone. The recorded
 * YouTube Harvest gives one Handle three Posts, each with one Metric Snapshot, a Handle Snapshot and four Raw
 * Payloads.
 */
@AppTest
class PlatformPurgeTest {

	@Autowired
	PurgeService purges;

	@Autowired
	SignIn signIn;

	@Autowired
	PlatformApiStub platformApi;

	@Autowired
	TestClock clock;

	@Autowired
	CollectedRows collected;

	@Autowired
	ManualRuns manualRuns;

	private WebTestClient admin;

	@BeforeEach
	void signInAsAdmin() {
		admin = signIn.asA(Role.ADMIN).mutateWith(csrf());
	}

	@Test
	void theNextPurgeDeletesEverythingCollectedFromThePlatformAndLogsIt() {
		long youTube = addHandle("youtube", "@NBA", "youtube/channels-for-handle-known.json");
		long youTubeRun = collect(youTube, "youtube/channels-by-id.json", "youtube/playlist-items-page-1.json",
				"youtube/playlist-items-page-2.json", "youtube/videos.json");
		long instagram = addHandle("instagram", "@nba", "instagram/business-discovery-lookup-known.json");
		long instagramRun = collect(instagram, "instagram/business-discovery-page-1.json",
				"instagram/business-discovery-page-2.json");

		requestPurge("youtube", "YouTube")
				.expectStatus().isAccepted()
				.expectBody()
				.jsonPath("$.platform").isEqualTo("youtube")
				.jsonPath("$.platformName").isEqualTo("YouTube")
				.jsonPath("$.requestedAt").isEqualTo(TestClock.START.toString());
		admin.get().uri("/api/purges").exchange()
				.expectBody()
				.jsonPath("$.pendingPlatformPurges[*].platform").isEqualTo(List.of("youtube"));
		assertThat(postCount(youTube)).as("nothing goes before the purge").isEqualTo(3);

		clock.advance(Duration.ofHours(4));
		purge();

		assertThat(postCount(youTube)).isZero();
		StepVerifier.create(collected.rawPayloadsOfRun(youTubeRun))
				.assertNext(rows -> assertThat(rows).isEmpty())
				.verifyComplete();
		assertThat(postCount(instagram)).isEqualTo(4);
		StepVerifier.create(collected.rawPayloadsOfRun(instagramRun))
				.assertNext(rows -> assertThat(rows).isNotEmpty())
				.verifyComplete();
		admin.get().uri("/api/handles/{id}", youTube).exchange()
				.expectStatus().isOk();
		admin.get().uri("/api/purges").exchange()
				.expectBody()
				.jsonPath("$.pendingPlatformPurges").isEmpty();
		String whole = "$[?(@.reason == 'WHOLE_PLATFORM_PURGE')]";
		admin.get().uri("/api/deletion-log").exchange()
				.expectBody()
				.jsonPath(whole + ".platform").isEqualTo(List.of("youtube"))
				.jsonPath(whole + ".scope").isEqualTo(List.of("PLATFORM"))
				.jsonPath(whole + ".requestedAt").isEqualTo(List.of(TestClock.START.toString()))
				.jsonPath(whole + ".completedAt").isEqualTo(List.of(clock.instant().toString()))
				.jsonPath(whole + ".posts").isEqualTo(List.of(3))
				.jsonPath(whole + ".metricSnapshots").isEqualTo(List.of(3))
				.jsonPath(whole + ".handleSnapshots").isEqualTo(List.of(1))
				.jsonPath(whole + ".rawPayloads").isEqualTo(List.of(4));
	}

	@Test
	void aPurgeIsCarriedOutOnce() {
		long youTube = addHandle("youtube", "@NBA", "youtube/channels-for-handle-known.json");
		requestPurge("youtube", "YouTube").expectStatus().isAccepted();
		requestPurge("youtube", "YouTube").expectStatus().isAccepted();
		clock.advance(Duration.ofHours(4));
		purge();

		collect(youTube, "youtube/channels-by-id.json", "youtube/playlist-items-page-1.json",
				"youtube/playlist-items-page-2.json", "youtube/videos.json");
		clock.advance(Duration.ofDays(1));
		purge();

		assertThat(postCount(youTube)).as("data collected after the purge stays").isEqualTo(3);
		admin.get().uri("/api/deletion-log").exchange()
				.expectBody()
				.jsonPath("$[?(@.reason == 'WHOLE_PLATFORM_PURGE')].posts").isEqualTo(List.of(0));
	}

	@Test
	void theConfirmationMustBeThePlatformsName() {
		requestPurge("youtube", "youtube")
				.expectStatus().isBadRequest()
				.expectBody()
				.jsonPath("$.detail").isEqualTo("Type the Platform's name, YouTube, to confirm the purge");
		requestPurge("nosuchplatform", "nosuchplatform")
				.expectStatus().isBadRequest();
		admin.get().uri("/api/purges").exchange()
				.expectBody()
				.jsonPath("$.pendingPlatformPurges").isEmpty();
	}

	@Test
	void aBlankConfirmationIsRefusedBeforeThePurgeIsConsidered() {
		requestPurge("youtube", " ")
				.expectStatus().isBadRequest()
				.expectBody()
				.jsonPath("$.detail").doesNotExist();
		admin.post().uri("/api/platforms/{key}/purges", "youtube").contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of()).exchange()
				.expectStatus().isBadRequest();
		admin.get().uri("/api/purges").exchange()
				.expectBody()
				.jsonPath("$.pendingPlatformPurges").isEmpty();
	}

	@Test
	void onlyAdminsCanStartIt() {
		for (Role role : List.of(Role.VIEWER, Role.OPERATOR)) {
			signIn.asA(role).mutateWith(csrf())
					.post().uri("/api/platforms/youtube/purges").contentType(MediaType.APPLICATION_JSON)
					.bodyValue(Map.of("confirmation", "YouTube")).exchange()
					.expectStatus().isForbidden()
					.expectBody().jsonPath("$.detail").isEqualTo("Not available to your role");
		}
		admin.get().uri("/api/purges").exchange()
				.expectBody()
				.jsonPath("$.pendingPlatformPurges").isEmpty();
	}

	private WebTestClient.ResponseSpec requestPurge(String platform, String confirmation) {
		return admin.post().uri("/api/platforms/{key}/purges", platform).contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("confirmation", confirmation)).exchange();
	}

	/** One check of the purge timer at the Clock's time. */
	private void purge() {
		StepVerifier.create(purges.runIfDue()).thenConsumeWhile(ran -> true).verifyComplete();
	}

	private int postCount(long handle) {
		return admin.get().uri("/api/handles/{id}/posts", handle).exchange()
				.expectStatus().isOk()
				.expectBodyList(Object.class).returnResult().getResponseBody().size();
	}

	private long addHandle(String platform, String name, String lookup) {
		platformApi.enqueueRecorded(lookup);
		Map<?, ?> brand = admin.post().uri("/api/brands").contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("name", "Brand of " + platform + name)).exchange()
				.expectStatus().isCreated()
				.expectBody(Map.class).returnResult().getResponseBody();
		Map<?, ?> handle = admin.post().uri("/api/brands/{id}/handles", brand.get("id"))
				.contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("platform", platform, "name", name)).exchange()
				.expectStatus().isCreated()
				.expectBody(Map.class).returnResult().getResponseBody();
		return ((Number) handle.get("id")).longValue();
	}

	/** A Manual Run on the given recordings; returns the run's id. */
	private long collect(long handle, String... recordings) {
		for (String recording : recordings) {
			platformApi.enqueueRecorded(recording);
		}
		return manualRuns.run(admin, handle).id();
	}
}
