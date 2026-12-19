package com.harvester.socialmediaharvester.client.recorded;

import static com.harvester.socialmediaharvester.client.recorded.RecordedRoute.get;
import static com.harvester.socialmediaharvester.client.recorded.RecordedRoute.post;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;

import org.springframework.http.HttpMethod;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.UriUtils;

/**
 * The routing table: which recording under {@code platform-responses/} answers each Platform call. The first route
 * that answers a request wins, so a narrower route comes before a wider one.
 */
final class RecordedResponses {

	private static final String YOUTUBE = "www.googleapis.com/youtube/v3";
	private static final String GRAPH = "graph.facebook.com/{version}";
	/** The account the Instagram recordings make Business Discovery calls through. */
	private static final String OUR_DISCOVERY_ACCOUNT = GRAPH + "/17841400000000001";
	private static final String NBA_ON_INSTAGRAM = "business_discovery.username(nba){";
	private static final String TEST_PAGE = GRAPH + "/109876543210987";

	static final List<RecordedRoute> ROUTES = List.of(
			get(YOUTUBE + "/channels", "youtube/channels-for-handle-known.json").where("forHandle", "@NBA"),
			get(YOUTUBE + "/channels", "youtube/channels-for-handle-unknown.json").whereGiven("forHandle"),
			get(YOUTUBE + "/channels", "youtube/channels-by-id.json").where("id", "UCWJ2lWNubArHWmf3FIHbfcQ"),
			get(YOUTUBE + "/channels", "youtube/channels-mine.json").where("mine", "true"),
			get(YOUTUBE + "/playlistItems", "youtube/playlist-items-page-2.json").where("pageToken", "EAAaBlBUOkNBSQ"),
			get(YOUTUBE + "/playlistItems", "youtube/playlist-items-page-1.json").without("pageToken"),
			get(YOUTUBE + "/videos", "youtube/videos.json"),
			get("youtubeanalytics.googleapis.com/v2/reports", "youtube/analytics-video-report.json"),
			post("oauth2.googleapis.com/token", "youtube/oauth-token-granted.json"),
			get("openidconnect.googleapis.com/v1/userinfo", "youtube/oauth-userinfo.json"),
			post("oauth2.googleapis.com/revoke", "youtube/oauth-revoked.json"),
			get(GRAPH + "/me/accounts", "instagram/me-accounts-discovery-ours.json")
					.where("fields", "name,instagram_business_account"),
			get(GRAPH + "/me/accounts", "facebook/me-accounts.json"),
			get(OUR_DISCOVERY_ACCOUNT, "instagram/business-discovery-lookup-known.json")
					.where("fields", NBA_ON_INSTAGRAM + "id}"),
			get(OUR_DISCOVERY_ACCOUNT, "instagram/business-discovery-page-2.json").whereStarts("fields",
					NBA_ON_INSTAGRAM + "media.after(QVFIUmlfY0h3OGtkS0JZAWE9xbEtLRmVJWXBqbVVnZAG5SV0F0ZAkxPdG1sZAnNn)"),
			get(OUR_DISCOVERY_ACCOUNT, "instagram/business-discovery-page-1.json")
					.whereStarts("fields", NBA_ON_INSTAGRAM + "id,"),
			get(OUR_DISCOVERY_ACCOUNT, "instagram/error-unknown-username.json")
					.whereStarts("fields", "business_discovery.username(").withStatus(400),
			get(TEST_PAGE, "facebook/page.json"),
			get(TEST_PAGE + "/feed", "facebook/feed-page-2.json").where("after", "QVFIUjFlZAEJ1N0ZAfYWZAhZA2Vy"),
			get(TEST_PAGE + "/feed", "facebook/feed-page-1.json").without("after"),
			get(TEST_PAGE + "/video_reels", "facebook/reels-page-1.json").without("after"));

	private RecordedResponses() {
	}

	/** The route whose recording answers this request, if any. */
	static Optional<RecordedRoute> routeFor(HttpMethod method, URI url) {
		MultiValueMap<String, String> parameters = decodedQuery(url);
		return ROUTES.stream()
				.filter(route -> route.answers(method, url, parameters))
				.findFirst();
	}

	private static MultiValueMap<String, String> decodedQuery(URI url) {
		MultiValueMap<String, String> decoded = new LinkedMultiValueMap<>();
		UriComponentsBuilder.fromUri(url).build(true).getQueryParams()
				.forEach((name, values) -> values.forEach(value -> decoded.add(UriUtils.decode(name,
						StandardCharsets.UTF_8), value == null ? "" : UriUtils.decode(value, StandardCharsets.UTF_8))));
		return decoded;
	}
}
