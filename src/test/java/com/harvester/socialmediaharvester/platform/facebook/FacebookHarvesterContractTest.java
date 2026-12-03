package com.harvester.socialmediaharvester.platform.facebook;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.web.reactive.function.client.WebClient;

import com.harvester.socialmediaharvester.client.Platform;
import com.harvester.socialmediaharvester.client.PlatformCalls;
import com.harvester.socialmediaharvester.client.PlatformHarvesterContract;
import com.harvester.socialmediaharvester.model.DayRuleKind;
import com.harvester.socialmediaharvester.model.HarvestRequest;
import com.harvester.socialmediaharvester.model.ReportedRateLimit;
import com.harvester.socialmediaharvester.model.Secret;
import com.harvester.socialmediaharvester.support.PlatformApiStub;

/**
 * Facebook passes the shared Harvester contract on our own test Page. Its recordings are transcribed from Meta's
 * documented Graph API answers ({@code /me/accounts}, the Page node, the {@code feed} and {@code video_reels} edges),
 * not recorded: the System User lists our Pages with their Page tokens, then the feed is read in two pages since the
 * Tracking Window's start and the Reels newest first until one is older than the window.
 */
class FacebookHarvesterContractTest extends PlatformHarvesterContract {

	static final String TEST_PAGE = "109876543210987";
	static final String SYSTEM_USER_TOKEN = "system-user-token-for-facebook-contract-test";
	static final String TEST_PAGE_TOKEN = "page-token-for-harvester-test-page";
	static final String APP_SECRET = "app-secret-for-facebook-contract-test";

	/** Three retries without the wait, and a timeout short enough for a test to reach. */
	static final PlatformCalls CALLS = new PlatformCalls(3, Duration.ofMillis(1), Duration.ofSeconds(2));

	static final ReportedRateLimit RATE_LIMIT =
			new ReportedRateLimit("meta", 70, 85, Duration.ofHours(1), Duration.ofMinutes(10));

	static final FacebookSchedulingSettings SCHEDULING = new FacebookSchedulingSettings(
			new FacebookSchedulingSettings.DefaultSchedule(List.of(LocalTime.of(11, 0)), DayRuleKind.EVERY_DAY, null,
					null, null, null),
			2, Duration.ofMinutes(10));

	/** Three feed Posts of the first page, one of the second (the other is the Reel's own feed entry), one Reel. */
	static final FacebookRetentionSettings RETENTION = new FacebookRetentionSettings(30, 730, 30);

	static final Set<String> TEST_PAGE_POSTS_IN_WINDOW = Set.of("109876543210987_122100000000000003",
			"109876543210987_122100000000000002", "109876543210987_122100000000000001",
			"109876543210987_122099999999999999", "1234567890123401");

	@Override
	protected Platform platform(Clock clock) {
		return platformFor(platformApi, clock, true);
	}

	static FacebookPlatform platformFor(PlatformApiStub stub, Clock clock, boolean publicPagesEnabled) {
		return new FacebookPlatform(settingsFor(stub.baseUrl(), SYSTEM_USER_TOKEN, publicPagesEnabled),
				WebClient.builder(), clock, SCHEDULING, RETENTION);
	}

	static FacebookSettings settingsFor(String stubBaseUrl, String systemUserToken, boolean publicPagesEnabled) {
		return new FacebookSettings(true, stubBaseUrl + "/facebook-graph", "v27.0", new Secret(systemUserToken),
				new Secret(APP_SECRET), publicPagesEnabled, 25, 14, null, CALLS, RATE_LIMIT);
	}

	static HarvestRequest testPageRequest(List<String> trackedPostIds) {
		return new HarvestRequest(TEST_PAGE, NOW.minus(Duration.ofDays(14)), trackedPostIds, "@harvestertestpage",
				null);
	}

	/** Our Pages with their tokens, the Page's counts, two feed pages and one page of Reels. */
	static void queueTheTestPage(PlatformApiStub stub) {
		stub.enqueueRecorded("facebook/me-accounts.json");
		queueTheTestPageReadWithItsToken(stub);
	}

	/** Everything after the token: the Page's counts, two feed pages and one page of Reels. */
	static void queueTheTestPageReadWithItsToken(PlatformApiStub stub) {
		stub.enqueueRecorded("facebook/page.json");
		stub.enqueueRecorded("facebook/feed-page-1.json");
		stub.enqueueRecorded("facebook/feed-page-2.json");
		stub.enqueueRecorded("facebook/reels-page-1.json");
	}

	@Override
	protected Scenario queueAHandleWhosePostsReachPastTheTrackingWindow() {
		queueTheTestPage(platformApi);
		return new Scenario(testPageRequest(List.of()), TEST_PAGE_POSTS_IN_WINDOW, 5);
	}

	/**
	 * A Tracked Post inside the window that the complete listing of the window's feed and Reels leaves out is gone:
	 * the feed is read by date ({@code since}), so every Post of the window is in it.
	 */
	@Override
	protected GoneScenario queueAHandleWithATrackedPostThePlatformSaysIsGone() {
		queueTheTestPage(platformApi);
		String deletedPost = "109876543210987_122100000000000999";
		return new GoneScenario(new Scenario(testPageRequest(List.of("1234567890123401", deletedPost)),
				TEST_PAGE_POSTS_IN_WINDOW, 5), deletedPost);
	}

	@Override
	protected List<String> queueAKnownHandleName() {
		platformApi.enqueueRecorded("facebook/me-accounts.json");
		return List.of("@harvestertestpage", TEST_PAGE);
	}

	@Override
	protected String queueAnUnknownHandleName() {
		platformApi.enqueueRecorded("facebook/me-accounts.json");
		platformApi.enqueueRecorded("facebook/error-unknown-alias.json", 404, Map.of());
		return "no.such.page.anywhere";
	}
}
