package com.harvester.socialmediaharvester.platform.youtube;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;

import org.springframework.web.reactive.function.client.WebClient;

import com.harvester.socialmediaharvester.client.Platform;
import com.harvester.socialmediaharvester.client.PlatformCalls;
import com.harvester.socialmediaharvester.client.PlatformHarvesterContract;
import com.harvester.socialmediaharvester.model.DayRuleKind;
import com.harvester.socialmediaharvester.model.HarvestRequest;
import com.harvester.socialmediaharvester.model.Secret;
import com.harvester.socialmediaharvester.support.PlatformApiStub;

/**
 * YouTube passes the shared Harvester contract. Its recordings: the NBA channel, two uploads-playlist pages where
 * the second reaches past a 14-day Tracking Window, and one {@code videos.list} batch for the three videos inside.
 */
class YouTubeHarvesterContractTest extends PlatformHarvesterContract {

	static final String NBA_CHANNEL = "UCWJ2lWNubArHWmf3FIHbfcQ";

	/** Every day at 09:00 UTC, four runs at once. */
	static final YouTubeSchedulingSettings SCHEDULING = new YouTubeSchedulingSettings(
			new YouTubeSchedulingSettings.DefaultSchedule(List.of(LocalTime.of(9, 0)), DayRuleKind.EVERY_DAY, null,
					null, null, null),
			4);

	/** Three retries without the wait, and a timeout short enough for a test to reach. */
	static final PlatformCalls CALLS = new PlatformCalls(3, Duration.ofMillis(1), Duration.ofSeconds(2));
	static final YouTubeRetentionSettings RETENTION = new YouTubeRetentionSettings(30, 730, 30);

	@Override
	protected Platform platform(Clock clock) {
		return platformFor(platformApi, clock);
	}

	static YouTubePlatform platformFor(PlatformApiStub stub, Clock clock) {
		YouTubeSettings settings = settingsFor(stub.baseUrl());
		return new YouTubePlatform(settings, WebClient.builder(), clock,
				new YouTubeLogin(settings, YouTubeLoginTest.loginSettings(stub), WebClient.builder(), clock),
				SCHEDULING, RETENTION);
	}

	static YouTubeSettings settingsFor(String stubBaseUrl) {
		return new YouTubeSettings(true, stubBaseUrl + "/youtube/v3", new Secret("youtube-api-key-for-contract-test"),
				14, null, CALLS, null);
	}

	@Override
	protected Scenario queueAHandleWhosePostsReachPastTheTrackingWindow() {
		platformApi.enqueueRecorded("youtube/channels-by-id.json");
		platformApi.enqueueRecorded("youtube/playlist-items-page-1.json");
		platformApi.enqueueRecorded("youtube/playlist-items-page-2.json");
		platformApi.enqueueRecorded("youtube/videos.json");
		HarvestRequest request = new HarvestRequest(NBA_CHANNEL, NOW.minus(Duration.ofDays(14)));
		return new Scenario(request, Set.of("Xq8VlTnD2aA", "Lw3pQmZ7cFo", "Rt5nYb0kJeU"), 4);
	}

	/** A Tracked Post YouTube's {@code videos.list} leaves out of its answer. */
	@Override
	protected GoneScenario queueAHandleWithATrackedPostThePlatformSaysIsGone() {
		Scenario scenario = queueAHandleWhosePostsReachPastTheTrackingWindow();
		String deletedVideo = "Dl7eTdV1dE0";
		HarvestRequest request = new HarvestRequest(NBA_CHANNEL, scenario.request().trackingWindowStart(),
				List.of("Xq8VlTnD2aA", deletedVideo));
		return new GoneScenario(new Scenario(request, scenario.postIdsInWindow(), scenario.calls()), deletedVideo);
	}

	@Override
	protected List<String> queueAKnownHandleName() {
		platformApi.enqueueRecorded("youtube/channels-for-handle-known.json");
		return List.of("@NBA", NBA_CHANNEL);
	}

	@Override
	protected String queueAnUnknownHandleName() {
		platformApi.enqueueRecorded("youtube/channels-for-handle-unknown.json");
		return "@no-such-handle-anywhere";
	}
}
