package com.harvester.socialmediaharvester.support;

import static com.harvester.socialmediaharvester.support.Brands.addBrand;

import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

/**
 * Adds Handles through the API, as an Admin does, and queues the recordings their Collection Runs read: the NBA's
 * for a YouTube Handle, our own test Handle's for Facebook.
 */
public final class Handles {

	public static final String FACEBOOK_TEST_HANDLE = "@harvestertestpage";

	private static final List<String> YOUTUBE_HARVEST = List.of("channels-by-id.json", "playlist-items-page-1.json",
			"playlist-items-page-2.json", "videos.json");
	private static final List<String> FACEBOOK_TEST_HANDLE_HARVEST = List.of("me-accounts.json", "page.json",
			"feed-page-1.json", "feed-page-2.json", "reels-page-1.json");

	private final PlatformApiStub platformApi;
	private final ManualRuns manualRuns;

	Handles(PlatformApiStub platformApi, ManualRuns manualRuns) {
		this.platformApi = platformApi;
		this.manualRuns = manualRuns;
	}

	/** A YouTube Handle under a new Brand, with its three Posts collected by a Manual Run. */
	public long harvestedYouTubeHandle(WebTestClient admin, String brand, String name, UnaryOperator<String> account) {
		long handle = addYouTubeHandle(admin, addBrand(admin, brand), name, account);
		queueYouTubeHarvest(account);
		manualRuns.run(admin, handle);
		return handle;
	}

	/** Our own Facebook test Handle under a new Brand, with its five Posts collected by a Manual Run. */
	public long harvestedFacebookTestHandle(WebTestClient admin, String brand) {
		long handle = addFacebookTestHandle(admin, addBrand(admin, brand));
		queueFacebookTestHandleHarvest();
		manualRuns.run(admin, handle);
		return handle;
	}

	/** Adds a YouTube Handle that YouTube finds from the NBA's recordings, edited into this account's. */
	public long addYouTubeHandle(WebTestClient admin, long brand, String name, UnaryOperator<String> account) {
		platformApi.enqueueRecorded("youtube/channels-for-handle-known.json", account);
		return addHandle(admin, brand, "youtube", name);
	}

	/** Adds our own Facebook test Handle, which Meta lists as ours. */
	public long addFacebookTestHandle(WebTestClient admin, long brand) {
		platformApi.enqueueRecorded("facebook/me-accounts.json");
		return addHandle(admin, brand, "facebook", FACEBOOK_TEST_HANDLE);
	}

	/** Queues what one Collection Run of a YouTube Handle reads: the NBA's recordings, each edited. */
	public void queueYouTubeHarvest(UnaryOperator<String> edit) {
		for (String recording : YOUTUBE_HARVEST) {
			platformApi.enqueueRecorded("youtube/" + recording, edit);
		}
	}

	/** Queues what one Collection Run of our own Facebook test Handle reads: its feed and its Reels. */
	public void queueFacebookTestHandleHarvest() {
		for (String recording : FACEBOOK_TEST_HANDLE_HARVEST) {
			platformApi.enqueueRecorded("facebook/" + recording);
		}
	}

	private static long addHandle(WebTestClient admin, long brand, String platform, String name) {
		Map<?, ?> added = admin.post().uri("/api/brands/{id}/handles", brand)
				.contentType(MediaType.APPLICATION_JSON)
				.bodyValue(Map.of("platform", platform, "name", name)).exchange()
				.expectStatus().isCreated()
				.expectBody(Map.class).returnResult().getResponseBody();
		return ((Number) added.get("id")).longValue();
	}
}
