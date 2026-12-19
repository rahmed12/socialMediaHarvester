package com.harvester.socialmediaharvester.client.recorded;

import static com.harvester.socialmediaharvester.client.recorded.RecordedRoute.get;
import static com.harvester.socialmediaharvester.client.recorded.RecordedRoute.post;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import org.springframework.http.HttpMethod;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.UriUtils;

/**
 * Which recording answers each Platform call, each route narrowed to the values its recording was captured for.
 * The first route that answers a request wins, so a narrower route comes before a wider one.
 */
final class RecordedRoutes {

	private static final String YOUTUBE = "www.googleapis.com/youtube/v3";
	private static final String GRAPH = "graph.facebook.com/{version:v[0-9.]+}";
	private static final String NBA_CHANNEL = "UCWJ2lWNubArHWmf3FIHbfcQ";
	private static final String NBA_VIDEOS = "Xq8VlTnD2aA,Lw3pQmZ7cFo,Rt5nYb0kJeU";
	/** The account the Instagram recordings make Business Discovery calls through. */
	private static final String OUR_DISCOVERY_ACCOUNT = GRAPH + "/17841400000000001";
	private static final String NBA_DISCOVERY_FIELDS_PREFIX = "business_discovery.username(nba){";
	private static final String TEST_PAGE = GRAPH + "/109876543210987";

	private final List<RecordedRoute> routes = List.of(
			get(YOUTUBE + "/channels", "youtube/channels-for-handle-known.json").where("forHandle", "@NBA"),
			get(YOUTUBE + "/channels", "youtube/channels-for-handle-unknown.json")
					.where("forHandle", "@no-such-handle"),
			get(YOUTUBE + "/channels", "youtube/channels-by-id.json").where("id", NBA_CHANNEL),
			get(YOUTUBE + "/channels", "youtube/channels-mine.json").where("mine", "true"),
			get(YOUTUBE + "/playlistItems", "youtube/playlist-items-page-2.json")
					.where("playlistId", "UUWJ2lWNubArHWmf3FIHbfcQ").where("pageToken", "EAAaBlBUOkNBSQ"),
			get(YOUTUBE + "/playlistItems", "youtube/playlist-items-page-1.json")
					.where("playlistId", "UUWJ2lWNubArHWmf3FIHbfcQ").without("pageToken"),
			get(YOUTUBE + "/videos", "youtube/videos.json").where("id", NBA_VIDEOS),
			get("youtubeanalytics.googleapis.com/v2/reports", "youtube/analytics-video-report.json")
					.where("ids", "channel==" + NBA_CHANNEL).where("filters", "video==" + NBA_VIDEOS),
			post("oauth2.googleapis.com/token", "youtube/oauth-token-granted.json")
					.where("grant_type", "authorization_code"),
			get("openidconnect.googleapis.com/v1/userinfo", "youtube/oauth-userinfo.json"),
			post("oauth2.googleapis.com/revoke", "youtube/oauth-revoked.json"),
			get(GRAPH + "/me/accounts", "instagram/me-accounts-discovery-ours.json")
					.where("fields", "name,instagram_business_account").without("after"),
			get(GRAPH + "/me/accounts", "facebook/me-accounts.json")
					.where("fields", "id,access_token", "id,name,username", "id,name,username,access_token")
					.without("after"),
			get(OUR_DISCOVERY_ACCOUNT, "instagram/business-discovery-lookup-known.json")
					.where("fields", NBA_DISCOVERY_FIELDS_PREFIX + "id}"),
			get(OUR_DISCOVERY_ACCOUNT, "instagram/business-discovery-page-2.json").whereStarts("fields",
					NBA_DISCOVERY_FIELDS_PREFIX
							+ "media.after(QVFIUmlfY0h3OGtkS0JZAWE9xbEtLRmVJWXBqbVVnZAG5SV0F0ZAkxPdG1sZAnNn)"),
			get(OUR_DISCOVERY_ACCOUNT, "instagram/business-discovery-page-1.json")
					.whereStarts("fields", NBA_DISCOVERY_FIELDS_PREFIX + "id,"),
			get(OUR_DISCOVERY_ACCOUNT, "instagram/error-unknown-username.json")
					.whereStarts("fields", "business_discovery.username(no.such.account.anywhere){").withStatus(400),
			get(TEST_PAGE, "facebook/page.json").where("fields", "id,name,username,link,followers_count,fan_count"),
			get(TEST_PAGE + "/feed", "facebook/feed-page-2.json").where("after", "QVFIUjFlZAEJ1N0ZAfYWZAhZA2Vy"),
			get(TEST_PAGE + "/feed", "facebook/feed-page-1.json").without("after"),
			get(TEST_PAGE + "/video_reels", "facebook/reels-page-1.json").without("after"));

	/** The route whose recording answers this request, if any. */
	Optional<RecordedRoute> routeFor(HttpMethod method, URI url, String formBody) {
		MultiValueMap<String, String> parameters = decoded(url.getRawQuery());
		parameters.addAll(decoded(formBody));
		return routes.stream()
				.filter(route -> route.answers(method, url, parameters))
				.findFirst();
	}

	Stream<String> recordings() {
		return routes.stream().map(RecordedRoute::recording).distinct();
	}

	/** @param encoded a query string or a form body, as sent */
	private static MultiValueMap<String, String> decoded(String encoded) {
		MultiValueMap<String, String> decoded = new LinkedMultiValueMap<>();
		UriComponentsBuilder.newInstance().query(encoded).build(true).getQueryParams()
				.forEach((name, values) -> values.forEach(value -> decoded.add(decodedText(name),
						decodedText(value))));
		return decoded;
	}

	/** A parameter given without {@code =} has the value {@code ""}. */
	private static String decodedText(String text) {
		return text == null ? "" : UriUtils.decode(text, StandardCharsets.UTF_8);
	}
}
