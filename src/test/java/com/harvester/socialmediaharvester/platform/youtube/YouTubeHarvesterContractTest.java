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
 * the second reaches past a 14-day Tracking Window, and one {@code videos.list} batch for the three videos inside;
 * for an Authorized Handle also one Analytics report on those three videos.
 */
class YouTubeHarvesterContractTest extends PlatformHarvesterContract {

	static final String NBA_CHANNEL = "UCWJ2lWNubArHWmf3FIHbfcQ";
	static final Secret OWNER_TOKEN = new Secret("ya29.owner-token-for-contract-test");
	static final Set<String> VIDEOS_IN_WINDOW = Set.of("Xq8VlTnD2aA", "Lw3pQmZ7cFo", "Rt5nYb0kJeU");

	/** Every day at 09:00 UTC, four runs at once, 10-minute slots. */
	static final YouTubeSchedulingSettings SCHEDULING = new YouTubeSchedulingSettings(
			new YouTubeSchedulingSettings.DefaultSchedule(List.of(LocalTime.of(9, 0)), DayRuleKind.EVERY_DAY, null,
					null, null, null),
			4, Duration.ofMinutes(10));

	/** Three retries without the wait, and a timeout no ordinary call to the stub reaches. */
	static final PlatformCalls CALLS = new PlatformCalls(3, Duration.ofMillis(1), Duration.ofSeconds(2));
	static final YouTubeRetentionSettings RETENTION = new YouTubeRetentionSettings(30, 730, 30, 21, 25);

	@Override
	protected Platform platform(Clock clock) {
		return platformFor(platformApi, clock);
	}

	static YouTubePlatform platformFor(PlatformApiStub stub, Clock clock) {
		return platformFor(stub, clock, CALLS);
	}

	static YouTubePlatform platformFor(PlatformApiStub stub, Clock clock, PlatformCalls calls) {
		YouTubeSettings settings = settingsFor(stub.baseUrl(), calls);
		YouTubeWebClients webClients = webClientsFor(settings, stub);
		return new YouTubePlatform(settings, analyticsSettingsFor(stub.baseUrl()), webClients, clock,
				new YouTubeLogin(settings, YouTubeLoginTest.loginSettings(stub), webClients, clock),
				SCHEDULING, RETENTION);
	}

	/** YouTube's WebClients as the app builds them, the Analytics API's pointed at {@code stub}. */
	static YouTubeWebClients webClientsFor(YouTubeSettings settings, PlatformApiStub stub) {
		return new YouTubeConfig().youTubeWebClients(settings, analyticsSettingsFor(stub.baseUrl()),
				WebClient.builder());
	}

	static YouTubeSettings settingsFor(String stubBaseUrl) {
		return settingsFor(stubBaseUrl, CALLS);
	}

	static YouTubeSettings settingsFor(String stubBaseUrl, PlatformCalls calls) {
		return new YouTubeSettings(true, stubBaseUrl + "/youtube/v3", new Secret("youtube-api-key-for-contract-test"),
				14, null, calls, null);
	}

	static YouTubeAnalyticsSettings analyticsSettingsFor(String stubBaseUrl) {
		return new YouTubeAnalyticsSettings(stubBaseUrl + "/youtube-analytics/v2",
				new YouTubeSettings.RateLimit(10000, 10), 200);
	}

	@Override
	protected Scenario queueAHandleWhosePostsReachPastTheTrackingWindow() {
		queueTheNbaPublicData();
		HarvestRequest request = new HarvestRequest(NBA_CHANNEL, NOW.minus(Duration.ofDays(14)));
		return new Scenario(request, VIDEOS_IN_WINDOW, 4);
	}

	@Override
	protected Scenario queueAnAuthorizedHandleWhosePostsReachPastTheTrackingWindow() {
		queueTheNbaPublicData();
		platformApi.enqueueRecorded("youtube/analytics-video-report.json");
		return new Scenario(authorizedRequest(), VIDEOS_IN_WINDOW, 5);
	}

	@Override
	protected Scenario queueAnAuthorizedHandleWhoseOwnerTokenIsRejected() {
		platformApi.enqueueRecordedError("youtube/error-invalid-credentials.json", 401);
		queueTheNbaPublicData();
		return new Scenario(authorizedRequest(), VIDEOS_IN_WINDOW, 5);
	}

	private void queueTheNbaPublicData() {
		platformApi.enqueueRecorded("youtube/channels-by-id.json");
		platformApi.enqueueRecorded("youtube/playlist-items-page-1.json");
		platformApi.enqueueRecorded("youtube/playlist-items-page-2.json");
		platformApi.enqueueRecorded("youtube/videos.json");
	}

	private static HarvestRequest authorizedRequest() {
		return new HarvestRequest(NBA_CHANNEL, NOW.minus(Duration.ofDays(14)), List.of(), null, OWNER_TOKEN);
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
