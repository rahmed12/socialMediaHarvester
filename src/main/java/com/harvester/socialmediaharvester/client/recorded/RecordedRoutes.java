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

import com.harvester.socialmediaharvester.model.RecordedConsent;

final class RecordedRoutes {

	private static final String YOUTUBE = "www.googleapis.com/youtube/v3";
	private static final String GRAPH = "graph.facebook.com/{version:v[0-9.]+}";
	private static final String NBA_CHANNEL = "UCWJ2lWNubArHWmf3FIHbfcQ";
	private static final String NBA_UPLOADS = "UUWJ2lWNubArHWmf3FIHbfcQ";
	private static final String NBA_VIDEOS = "Xq8VlTnD2aA,Lw3pQmZ7cFo,Rt5nYb0kJeU";
	private static final String OUR_DISCOVERY_ACCOUNT = GRAPH + "/17841400000000001";
	private static final String NBA_DISCOVERY_FIELDS_PREFIX = "business_discovery.username(nba){";
	private static final String NBA_MEDIA_PAGE_1_AFTER =
			"QVFIUmlfY0h3OGtkS0JZAWE9xbEtLRmVJWXBqbVVnZAG5SV0F0ZAkxPdG1sZAnNn";
	private static final String NBA_INSTAGRAM_ACCOUNT = GRAPH + "/17841401441775531";
	private static final String NBA_INSTAGRAM_MEDIA = "{media:1804771234567890[1-5]}";
	private static final String TEST_PAGE = GRAPH + "/109876543210987";
	private static final String TEST_PAGE_POSTS = "{post:122100000000000001|122100000000000002|122100000000000003"
			+ "|122099999999999999|122100000000000010|122099999999999990}";
	private static final String LIFETIME = "lifetime";
	private static final String GOOGLE_TOKEN = "oauth2.googleapis.com/token";
	private static final String META_TOKEN = GRAPH + "/oauth/access_token";

	private final List<RecordedRoute> routes = List.of(
			get(YOUTUBE + "/channels", "youtube/channels-for-handle-known.json").where("forHandle", "@NBA"),
			get(YOUTUBE + "/channels", "youtube/channels-for-handle-unknown.json")
					.where("forHandle", "@no-such-handle"),
			get(YOUTUBE + "/channels", "youtube/channels-by-id.json").where("id", NBA_CHANNEL),
			get(YOUTUBE + "/channels", "youtube/channels-mine.json").where("mine", "true"),
			get(YOUTUBE + "/playlistItems", "youtube/playlist-items-page-2.json")
					.where("playlistId", NBA_UPLOADS).where("pageToken", "EAAaBlBUOkNBSQ"),
			get(YOUTUBE + "/playlistItems", "youtube/playlist-items-page-1.json")
					.where("playlistId", NBA_UPLOADS).without("pageToken"),
			get(YOUTUBE + "/videos", "youtube/videos.json").where("id", NBA_VIDEOS),
			get("youtubeanalytics.googleapis.com/v2/reports", "youtube/analytics-video-report.json")
					.where("ids", "channel==" + NBA_CHANNEL).where("filters", "video==" + NBA_VIDEOS),
			post(GOOGLE_TOKEN, "youtube/oauth-token-granted.json")
					.where("grant_type", "authorization_code").where("code", RecordedConsent.CODE),
			post(GOOGLE_TOKEN, "youtube/oauth-token-refreshed.json")
					.where("grant_type", "refresh_token").where("refresh_token", "1//fixture-owner-refresh-token"),
			get("openidconnect.googleapis.com/v1/userinfo", "youtube/oauth-userinfo.json"),
			post("oauth2.googleapis.com/revoke", "youtube/oauth-revoked.json"),
			post(META_TOKEN, "meta/oauth-access-token.json").where("code", RecordedConsent.CODE),
			post(META_TOKEN, "meta/oauth-long-lived-token.json").where("grant_type", "fb_exchange_token")
					.where("fb_exchange_token", "EAAfixture-owner-short-lived-user-token"),
			get(GRAPH + "/me", "meta/me.json").where("fields", "id,name"),
			// Hand-made from the captured Instagram and Facebook permissions: one request answers both Meta Logins.
			get(GRAPH + "/me/permissions", "meta/permissions-granted.json"),
			get(GRAPH + "/me/accounts", "instagram/me-accounts-with-instagram.json")
					.where("fields", "id,name,access_token,instagram_business_account{id,username}").without("after"),
			get(GRAPH + "/me/accounts", "instagram/me-accounts-discovery-ours.json")
					.where("fields", "name,instagram_business_account").without("after"),
			get(GRAPH + "/me/accounts", "facebook/me-accounts.json")
					.where("fields", "id,access_token", "id,name,username", "id,name,username,access_token")
					.without("after"),
			get(OUR_DISCOVERY_ACCOUNT, "instagram/business-discovery-lookup-known.json")
					.where("fields", NBA_DISCOVERY_FIELDS_PREFIX + "id}"),
			get(OUR_DISCOVERY_ACCOUNT, "instagram/business-discovery-page-2.json").whereStarts("fields",
					NBA_DISCOVERY_FIELDS_PREFIX
							+ "media.after(" + NBA_MEDIA_PAGE_1_AFTER + ")"),
			get(OUR_DISCOVERY_ACCOUNT, "instagram/business-discovery-page-1.json")
					.whereStarts("fields", NBA_DISCOVERY_FIELDS_PREFIX + "id,"),
			get(OUR_DISCOVERY_ACCOUNT, "instagram/error-unknown-username.json")
					.whereStarts("fields", "business_discovery.username(no.such.account.anywhere){").withStatus(400),
			get(NBA_INSTAGRAM_ACCOUNT, "instagram/owner-account.json")
					.where("fields", "id,username,name,followers_count,media_count"),
			get(NBA_INSTAGRAM_ACCOUNT + "/media", "instagram/owner-media-page-2.json")
					.where("after", NBA_MEDIA_PAGE_1_AFTER),
			get(NBA_INSTAGRAM_ACCOUNT + "/media", "instagram/owner-media-page-1.json").without("after"),
			// Insights were recorded for one Post only, so they answer for every recorded Post.
			get(GRAPH + "/" + NBA_INSTAGRAM_MEDIA + "/insights", "instagram/media-insights.json")
					.where("metric", "views,reach,likes,comments,shares,saved").where("period", LIFETIME),
			get(TEST_PAGE, "facebook/page.json").where("fields", "id,name,username,link,followers_count,fan_count"),
			get(TEST_PAGE + "/feed", "facebook/feed-page-2.json").where("after", "QVFIUjFlZAEJ1N0ZAfYWZAhZA2Vy"),
			get(TEST_PAGE + "/feed", "facebook/feed-page-1.json").without("after"),
			get(TEST_PAGE + "/video_reels", "facebook/reels-page-1.json").without("after"),
			// Insights were recorded for one Page Post only, so they answer for every recorded one.
			get(TEST_PAGE + "_" + TEST_PAGE_POSTS + "/insights", "facebook/post-insights.json")
					.where("metric", "post_media_view,post_total_media_view_unique").where("period", LIFETIME));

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

	private static MultiValueMap<String, String> decoded(String encoded) {
		MultiValueMap<String, String> decoded = new LinkedMultiValueMap<>();
		UriComponentsBuilder.newInstance().query(encoded).build(true).getQueryParams()
				.forEach((name, values) -> values.forEach(value -> decoded.add(decodedText(name),
						decodedText(value))));
		return decoded;
	}

	private static String decodedText(String text) {
		return text == null ? "" : UriUtils.decode(text, StandardCharsets.UTF_8);
	}
}
