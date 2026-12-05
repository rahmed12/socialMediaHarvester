package com.harvester.socialmediaharvester.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.csrf;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.model.CollectionRun;
import com.harvester.socialmediaharvester.model.CollectionRunKind;
import com.harvester.socialmediaharvester.model.Role;
import com.harvester.socialmediaharvester.platform.youtube.YouTubeSchedulingSettings;
import com.harvester.socialmediaharvester.platform.youtube.YouTubeSettings;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.PlatformApiStub;
import com.harvester.socialmediaharvester.support.SchedulerWakeUps;
import com.harvester.socialmediaharvester.support.SignIn;
import com.harvester.socialmediaharvester.support.TestClock;

/** With YouTube's {@code max-parallel-runs} at 1, due runs start one at a time, the most overdue first. */
@AppTest
@TestPropertySource(properties = YouTubeSchedulingSettings.PREFIX + ".max-parallel-runs=1")
class CollectionSchedulerParallelRunsTest {

	@Autowired
	SignIn signIn;

	@Autowired
	PlatformApiStub platformApi;

	@Autowired
	TestClock clock;

	@Autowired
	SchedulerWakeUps scheduler;

	@Autowired
	RateLimitService rateLimits;

	@Autowired
	PlatformRegistry platforms;

	@Autowired
	YouTubeSettings youTubeSettings;

	@Test
	void runsWaitingForTheRateLimitStartMostOverdueFirstAndOneAtATime() {
		WebTestClient admin = signIn.asFirstAdmin().mutateWith(csrf());
		long brand = idOf(admin.post().uri("/api/brands").contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("name", "NBA")).exchange());
		long nba = youTubeHandle(admin, brand, "@NBA", "UCWJ2lWNubArHWmf3FIHbfcQ");
		long nbaTv = youTubeHandle(admin, brand, "@NBATV", "UCTVnbaTVnbaTVnbaTVnbaTV");
		admin.put().uri("/api/handles/{id}/schedule", nbaTv).contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("times", List.of("08:30"), "dayRule", "EVERY_DAY")).exchange()
				.expectStatus().isOk();
		clock.setInstant(Instant.parse("2026-01-01T08:30:00Z"));
		useUpWhatScheduledRunsMayUse();
		assertThat(scheduler.wakeUp()).isEmpty();
		clock.setInstant(Instant.parse("2026-01-01T09:00:00Z"));
		assertThat(scheduler.wakeUp()).isEmpty();

		clock.setInstant(Instant.parse("2026-01-02T08:00:00Z"));
		queueTheNbaHarvest();
		List<CollectionRun> first = scheduler.wakeUp();
		queueTheNbaHarvest();
		List<CollectionRun> second = scheduler.wakeUp();

		assertThat(first).extracting(CollectionRun::handleId).containsExactly(nbaTv);
		assertThat(second).extracting(CollectionRun::handleId).containsExactly(nba);
	}

	private long youTubeHandle(WebTestClient admin, long brand, String name, String channelId) {
		platformApi.enqueueRecorded("youtube/channels-for-handle-known.json",
				answer -> answer.replace("UCWJ2lWNubArHWmf3FIHbfcQ", channelId));
		return idOf(admin.post().uri("/api/brands/{id}/handles", brand).contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("platform", "youtube", "name", name)).exchange());
	}

	private static long idOf(WebTestClient.ResponseSpec created) {
		Map<?, ?> body = created.expectStatus().isCreated().expectBody(Map.class).returnResult().getResponseBody();
		return ((Number) body.get("id")).longValue();
	}

	private void useUpWhatScheduledRunsMayUse() {
		int cap = youTubeSettings.rateLimit().dailyCap();
		rateLimits.counterFor(platforms.switchedOn("youtube"), CollectionRunKind.SCHEDULED)
				.charge(cap - cap * youTubeSettings.rateLimit().reservePercent() / 100).block();
	}

	private void queueTheNbaHarvest() {
		for (String recording : List.of("channels-by-id.json", "playlist-items-page-1.json",
				"playlist-items-page-2.json", "videos.json")) {
			platformApi.enqueueRecorded("youtube/" + recording);
		}
	}
}
