package com.harvester.socialmediaharvester.platform.instagram;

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
 * Instagram passes the shared Harvester contract. Its recordings, transcribed from Meta's documented Business
 * Discovery answer rather than recorded: two pages of the NBA's media, newest first, where the second reaches past a
 * 14-day Tracking Window. The first page also carries the account counts.
 */
class InstagramHarvesterContractTest extends PlatformHarvesterContract {

	static final String NBA_ACCOUNT = "17841401441775531";
	static final String OUR_DISCOVERY_ACCOUNT = "17841400000000001";
	static final String SYSTEM_USER_TOKEN = "system-user-token-for-contract-test";
	static final String APP_SECRET = "app-secret-for-contract-test";
	static final String OWNER_PAGE_TOKEN = "owner-page-token-for-contract-test";
	static final String META_APP_ID = "meta-app-id-for-contract-test";

	/** Facebook Login for Business by its permissions, without a login configuration. */
	static final InstagramLoginSettings LOGIN =
			new InstagramLoginSettings(META_APP_ID, null, "https://www.facebook.test/v27.0/dialog/oauth");

	/** Three retries without the wait, and a timeout short enough for a test to reach. */
	static final PlatformCalls CALLS = new PlatformCalls(3, Duration.ofMillis(1), Duration.ofSeconds(2));

	static final ReportedRateLimit RATE_LIMIT =
			new ReportedRateLimit("meta", 70, 85, Duration.ofHours(1), Duration.ofMinutes(10));

	static final InstagramSchedulingSettings SCHEDULING = new InstagramSchedulingSettings(
			new InstagramSchedulingSettings.DefaultSchedule(List.of(LocalTime.of(10, 0)), DayRuleKind.EVERY_DAY, null,
					null, null, null),
			2, Duration.ofMinutes(10));

	static final InstagramRetentionSettings RETENTION = new InstagramRetentionSettings(30, 730, 30);

	static final Set<String> NBA_POSTS_IN_WINDOW =
			Set.of("18047712345678901", "18047712345678902", "18047712345678903", "18047712345678904");

	@Override
	protected Platform platform(Clock clock) {
		return platformFor(platformApi, clock);
	}

	static InstagramPlatform platformFor(PlatformApiStub stub, Clock clock) {
		InstagramSettings settings = settingsFor(stub.baseUrl(), SYSTEM_USER_TOKEN);
		return new InstagramPlatform(settings, LOGIN, webClientFor(settings), clock, SCHEDULING, RETENTION);
	}

	/** Instagram's WebClient as the app builds it. */
	static InstagramWebClient webClientFor(InstagramSettings settings) {
		return new InstagramConfig().instagramWebClient(settings, WebClient.builder());
	}

	static InstagramSettings settingsFor(String stubBaseUrl, String systemUserToken) {
		return settingsFor(stubBaseUrl, systemUserToken, null);
	}

	/** With Instagram's own System User token and Facebook's, which Business Discovery falls back to. */
	static InstagramSettings settingsFor(String stubBaseUrl, String systemUserToken, String facebookSystemUserToken) {
		return new InstagramSettings(true, stubBaseUrl + "/facebook-graph", "v27.0",
				new Secret(systemUserToken), new Secret(facebookSystemUserToken), new Secret(APP_SECRET), 50, 14, null,
				CALLS, RATE_LIMIT);
	}

	static HarvestRequest nbaRequest(List<String> trackedPostIds) {
		return new HarvestRequest(NBA_ACCOUNT, NOW.minus(Duration.ofDays(14)), trackedPostIds, "@nba", null);
	}

	/**
	 * The System User's Pages, one of them linked to {@link #OUR_DISCOVERY_ACCOUNT}: the lookup a fresh Instagram makes
	 * before its first Business Discovery call.
	 */
	static void queueOurDiscoveryAccount(PlatformApiStub stub) {
		stub.enqueueRecorded("instagram/me-accounts-discovery-ours.json");
	}

	/** Our discovery account's lookup, then the NBA's two pages of Business Discovery. */
	static void queueTheNbaPages(PlatformApiStub stub) {
		queueOurDiscoveryAccount(stub);
		stub.enqueueRecorded("instagram/business-discovery-page-1.json");
		stub.enqueueRecorded("instagram/business-discovery-page-2.json");
	}

	@Override
	protected Scenario queueAHandleWhosePostsReachPastTheTrackingWindow() {
		queueTheNbaPages(platformApi);
		return new Scenario(nbaRequest(List.of()), NBA_POSTS_IN_WINDOW, 3);
	}

	/**
	 * Read with the owner's Page token: the account, two pages of its media (the second reaching past the window),
	 * then each Post's lifetime Insights. The owner's recordings are transcribed from Meta's documented IG User,
	 * IG User Media and IG Media Insights answers, not recorded.
	 */
	@Override
	protected Scenario queueAnAuthorizedHandleWhosePostsReachPastTheTrackingWindow() {
		queueTheOwnersNbaHarvest(platformApi);
		return new Scenario(nbaRequestWithOwnerToken(), NBA_POSTS_IN_WINDOW, 3 + NBA_POSTS_IN_WINDOW.size());
	}

	/** Meta refuses the owner's Page token (OAuthException 190); Business Discovery reads the Public Data. */
	@Override
	protected Scenario queueAnAuthorizedHandleWhoseOwnerTokenIsRejected() {
		platformApi.enqueueRecorded("instagram/error-invalid-access-token.json", 400, Map.of());
		queueTheNbaPages(platformApi);
		return new Scenario(nbaRequestWithOwnerToken(), NBA_POSTS_IN_WINDOW, 4);
	}

	static HarvestRequest nbaRequestWithOwnerToken() {
		return new HarvestRequest(NBA_ACCOUNT, NOW.minus(Duration.ofDays(14)), List.of(), "@nba",
				new Secret(OWNER_PAGE_TOKEN));
	}

	static void queueTheOwnersNbaHarvest(PlatformApiStub stub) {
		stub.enqueueRecorded("instagram/owner-account.json");
		stub.enqueueRecorded("instagram/owner-media-page-1.json");
		stub.enqueueRecorded("instagram/owner-media-page-2.json");
		for (int post = 0; post < NBA_POSTS_IN_WINDOW.size(); post++) {
			stub.enqueueRecorded("instagram/media-insights.json");
		}
	}

	/**
	 * Business Discovery can't read one Post by its id, so a Tracked Post inside the window that the complete
	 * newest-first listing of the window leaves out is gone.
	 */
	@Override
	protected GoneScenario queueAHandleWithATrackedPostThePlatformSaysIsGone() {
		queueTheNbaPages(platformApi);
		String deletedPost = "18047712345678999";
		return new GoneScenario(new Scenario(nbaRequest(List.of("18047712345678902", deletedPost)),
				NBA_POSTS_IN_WINDOW, 3), deletedPost);
	}

	@Override
	protected List<String> queueAKnownHandleName() {
		queueOurDiscoveryAccount(platformApi);
		platformApi.enqueueRecorded("instagram/business-discovery-lookup-known.json");
		return List.of("@nba", NBA_ACCOUNT);
	}

	@Override
	protected String queueAnUnknownHandleName() {
		queueOurDiscoveryAccount(platformApi);
		platformApi.enqueueRecorded("instagram/error-unknown-username.json", 400, Map.of());
		return "no.such.account.anywhere";
	}
}
