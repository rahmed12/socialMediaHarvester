package com.harvester.socialmediaharvester.client.recorded;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.FieldSource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.client.ExchangeFunctions;
import org.springframework.web.reactive.function.client.WebClient;

import com.harvester.socialmediaharvester.exception.NoRecordingException;
import com.harvester.socialmediaharvester.model.RecordedConsent;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

class RecordedResponsesConnectorTest {

	private static final String YOUTUBE = "https://www.googleapis.com/youtube/v3";
	private static final String GRAPH = "https://graph.facebook.com/v27.0";
	private static final String NBA_CHANNEL = "UCWJ2lWNubArHWmf3FIHbfcQ";
	private static final String NBA_UPLOADS = "UUWJ2lWNubArHWmf3FIHbfcQ";
	private static final String OUR_DISCOVERY_ACCOUNT = "17841400000000001";
	private static final String TEST_PAGE = "109876543210987";
	private static final String NBA_INSTAGRAM_ACCOUNT = GRAPH + "/17841401441775531";
	private static final String NBA_MEDIA_PAGE_1_AFTER =
			"QVFIUmlfY0h3OGtkS0JZAWE9xbEtLRmVJWXBqbVVnZAG5SV0F0ZAkxPdG1sZAnNn";
	private static final String NBA_MEDIA_FIELDS = "id,caption,media_type,media_product_type,timestamp,permalink,"
			+ "thumbnail_url,media_url,like_count,comments_count";
	private static final String INSTAGRAM_INSIGHTS = "/insights?metric=views,reach,likes,comments,shares,saved"
			+ "&period=lifetime";
	private static final String FACEBOOK_INSIGHTS = "/insights?metric=post_media_view,post_total_media_view_unique"
			+ "&period=lifetime";
	private static final String NBA_VIDEOS = "Xq8VlTnD2aA,Lw3pQmZ7cFo,Rt5nYb0kJeU";
	private static final String GOOGLE_TOKEN = "https://oauth2.googleapis.com/token";
	private static final String META_TOKEN = GRAPH + "/oauth/access_token";
	private static final String GRANTED_REFRESH_TOKEN = "1//fixture-owner-refresh-token";
	private static final Clock A_DAY_AFTER_THE_NEWEST_RECORDED_TIME =
			Clock.fixed(Instant.parse("2026-01-01T22:15:00Z"), ZoneOffset.UTC);

	record Call(String url, String recording, int status) {

		@Override
		public String toString() {
			return url + " -> " + recording;
		}
	}

	static final List<Call> GETS = List.of(
			new Call(YOUTUBE + "/channels?part=id&forHandle=@NBA", "youtube/channels-for-handle-known.json", 200),
			new Call(YOUTUBE + "/channels?part=id&forHandle=@no-such-handle",
					"youtube/channels-for-handle-unknown.json", 200),
			new Call(YOUTUBE + "/channels?part=snippet,statistics,contentDetails&id=" + NBA_CHANNEL,
					"youtube/channels-by-id.json", 200),
			new Call(YOUTUBE + "/channels?part=snippet&mine=true&maxResults=50", "youtube/channels-mine.json", 200),
			new Call(YOUTUBE + "/playlistItems?part=contentDetails&playlistId=" + NBA_UPLOADS + "&maxResults=50",
					"youtube/playlist-items-page-1.json", 200),
			new Call(YOUTUBE + "/playlistItems?part=contentDetails&playlistId=" + NBA_UPLOADS
					+ "&maxResults=50&pageToken=EAAaBlBUOkNBSQ", "youtube/playlist-items-page-2.json", 200),
			new Call(YOUTUBE + "/videos?part=snippet,contentDetails,statistics,liveStreamingDetails&id=" + NBA_VIDEOS,
					"youtube/videos.json", 200),
			new Call("https://youtubeanalytics.googleapis.com/v2/reports?ids=channel==" + NBA_CHANNEL
					+ "&startDate=2005-02-14&endDate=2026-12-19&metrics=views&dimensions=video&filters=video=="
					+ NBA_VIDEOS, "youtube/analytics-video-report.json", 200),
			new Call("https://openidconnect.googleapis.com/v1/userinfo", "youtube/oauth-userinfo.json", 200),
			new Call(GRAPH + "/me?fields=id,name", "meta/me.json", 200),
			new Call(GRAPH + "/me/permissions", "meta/permissions-granted.json", 200),
			new Call(GRAPH + "/me/accounts?fields=id,name,access_token,instagram_business_account{id,username}"
					+ "&limit=100", "instagram/me-accounts-with-instagram.json", 200),
			new Call(GRAPH + "/me/accounts?fields=name,instagram_business_account&limit=100",
					"instagram/me-accounts-discovery-ours.json", 200),
			new Call(GRAPH + "/" + OUR_DISCOVERY_ACCOUNT + "?fields=business_discovery.username(nba){id}",
					"instagram/business-discovery-lookup-known.json", 200),
			new Call(GRAPH + "/" + OUR_DISCOVERY_ACCOUNT
					+ "?fields=business_discovery.username(no.such.account.anywhere){id}",
					"instagram/error-unknown-username.json", 400),
			new Call(GRAPH + "/" + OUR_DISCOVERY_ACCOUNT + "?fields=business_discovery.username(nba)"
					+ "{id,username,name,followers_count,media_count,media.limit(50){id,caption}}",
					"instagram/business-discovery-page-1.json", 200),
			new Call(GRAPH + "/" + OUR_DISCOVERY_ACCOUNT + "?fields=business_discovery.username(nba)"
					+ "{media.after(" + NBA_MEDIA_PAGE_1_AFTER + ").limit(50){id}}",
					"instagram/business-discovery-page-2.json", 200),
			new Call(GRAPH + "/me/accounts?fields=id,access_token&limit=100", "facebook/me-accounts.json", 200),
			new Call(GRAPH + "/me/accounts?fields=id,name,username&limit=100", "facebook/me-accounts.json", 200),
			new Call(GRAPH + "/" + TEST_PAGE + "?fields=id,name,username,link,followers_count,fan_count",
					"facebook/page.json", 200),
			new Call(GRAPH + "/" + TEST_PAGE + "/feed?fields=id,message&limit=25&since=1765000000",
					"facebook/feed-page-1.json", 200),
			new Call(GRAPH + "/" + TEST_PAGE + "/feed?fields=id,message&limit=25&after=QVFIUjFlZAEJ1N0ZAfYWZAhZA2Vy"
					+ "&since=1765000000", "facebook/feed-page-2.json", 200),
			new Call(GRAPH + "/" + TEST_PAGE + "/video_reels?fields=id&limit=25", "facebook/reels-page-1.json", 200),
			new Call(NBA_INSTAGRAM_ACCOUNT + "?fields=id,username,name,followers_count,media_count",
					"instagram/owner-account.json", 200),
			new Call(NBA_INSTAGRAM_ACCOUNT + "/media?fields=" + NBA_MEDIA_FIELDS + "&since=1765000000&limit=50",
					"instagram/owner-media-page-1.json", 200),
			new Call(NBA_INSTAGRAM_ACCOUNT + "/media?fields=" + NBA_MEDIA_FIELDS + "&since=1765000000&limit=50"
					+ "&after=" + NBA_MEDIA_PAGE_1_AFTER, "instagram/owner-media-page-2.json", 200),
			new Call(GRAPH + "/18047712345678901" + INSTAGRAM_INSIGHTS, "instagram/media-insights.json", 200),
			new Call(GRAPH + "/18047712345678905" + INSTAGRAM_INSIGHTS, "instagram/media-insights.json", 200),
			new Call(GRAPH + "/" + TEST_PAGE + "_122100000000000001" + FACEBOOK_INSIGHTS,
					"facebook/post-insights.json", 200),
			new Call(GRAPH + "/" + TEST_PAGE + "_122099999999999999" + FACEBOOK_INSIGHTS,
					"facebook/post-insights.json", 200),
			new Call(GRAPH + "/" + TEST_PAGE + "_122100000000000010" + FACEBOOK_INSIGHTS,
					"facebook/post-insights.json", 200));

	record FormCall(String url, MultiValueMap<String, String> form, String recording) {

		@Override
		public String toString() {
			return url + " " + form + " -> " + recording;
		}
	}

	static final List<FormCall> POSTS = List.of(
			new FormCall(GOOGLE_TOKEN, form("grant_type", "authorization_code", "code", RecordedConsent.CODE),
					"youtube/oauth-token-granted.json"),
			new FormCall(GOOGLE_TOKEN, form("grant_type", "refresh_token", "refresh_token", GRANTED_REFRESH_TOKEN),
					"youtube/oauth-token-refreshed.json"),
			new FormCall(META_TOKEN, form("client_id", "an-app", "code", RecordedConsent.CODE),
					"meta/oauth-access-token.json"),
			new FormCall(META_TOKEN, form("grant_type", "fb_exchange_token", "fb_exchange_token",
					"EAAfixture-owner-short-lived-user-token"), "meta/oauth-long-lived-token.json"));

	static final List<FormCall> UNRECORDED_FORMS = List.of(
			new FormCall(GOOGLE_TOKEN, form("grant_type", "authorization_code", "code", "another-code"), null),
			new FormCall(GOOGLE_TOKEN, form("grant_type", "refresh_token", "refresh_token", "another-token"), null),
			new FormCall(META_TOKEN, form("client_id", "an-app", "code", "another-code"), null),
			new FormCall(META_TOKEN, form("grant_type", "fb_exchange_token", "fb_exchange_token", "another-token"),
					null));

	static final List<String> UNRECORDED = List.of(
			YOUTUBE + "/channels?part=id&forHandle=@somebody-else",
			YOUTUBE + "/channels?part=snippet,statistics,contentDetails&id=UCsomeOtherChannel00000",
			YOUTUBE + "/playlistItems?part=contentDetails&playlistId=UUsomeOtherChannel00000&maxResults=50",
			YOUTUBE + "/playlistItems?part=contentDetails&playlistId=" + NBA_UPLOADS
					+ "&maxResults=50&pageToken=EAAaBlBUOkNBUQ",
			YOUTUBE + "/videos?part=snippet&id=Hg2cWs9aPzM",
			YOUTUBE + "/videos?part=snippet&id=Xq8VlTnD2aA",
			"https://youtubeanalytics.googleapis.com/v2/reports?ids=channel==UCsomeOtherChannel00000&filters=video=="
					+ NBA_VIDEOS,
			"https://youtubeanalytics.googleapis.com/v2/reports?ids=channel==" + NBA_CHANNEL
					+ "&filters=video==Hg2cWs9aPzM",
			GRAPH + "/" + OUR_DISCOVERY_ACCOUNT + "?fields=business_discovery.username(somebody){id}",
			GRAPH + "/me/accounts?fields=id,name&limit=100",
			GRAPH + "/me?fields=id,name,email",
			GRAPH + "/me/accounts?fields=id,access_token&limit=100&after=MTA5ODc2NTQzMjEwOTg4",
			GRAPH + "/" + TEST_PAGE + "?fields=id",
			GRAPH + "/extra/" + TEST_PAGE + "?fields=id,name,username,link,followers_count,fan_count",
			NBA_INSTAGRAM_ACCOUNT + "?fields=id,username",
			GRAPH + "/17841401441775532?fields=id,username,name,followers_count,media_count",
			NBA_INSTAGRAM_ACCOUNT + "/media?fields=" + NBA_MEDIA_FIELDS + "&limit=50&after=QVFIUm5PaVpuOUt0Wm9xcGtCZAG5"
					+ "aVXhBNUt3S0FmbmR0YlpBRWdSRVFHcjFn",
			GRAPH + "/18047712345678906" + INSTAGRAM_INSIGHTS,
			GRAPH + "/18047712345678901/insights?metric=views&period=lifetime",
			GRAPH + "/18047712345678901/insights?metric=views,reach,likes,comments,shares,saved&period=day",
			GRAPH + "/" + TEST_PAGE + "_122100000000000004" + FACEBOOK_INSIGHTS,
			GRAPH + "/" + TEST_PAGE + "_122100000000000001/insights?metric=post_media_view&period=lifetime",
			GRAPH + "/" + TEST_PAGE + "_122100000000000001/insights?metric=post_media_view,"
					+ "post_total_media_view_unique&period=day",
			GRAPH + "/109876543210988_122100000000000001" + FACEBOOK_INSIGHTS,
			YOUTUBE + "/search?part=snippet&q=nba");

	private final WebClient platform = recordedAt(A_DAY_AFTER_THE_NEWEST_RECORDED_TIME);

	@ParameterizedTest
	@FieldSource("GETS")
	void aRecordedRequestIsAnsweredWithItsRecording(Call call) {
		StepVerifier.create(get(call.url()).exchangeToMono(response -> response.toEntity(String.class)))
				.assertNext(answer -> {
					assertThat(answer.getStatusCode().value()).isEqualTo(call.status());
					assertThat(answer.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
					assertThat(answer.getBody()).isEqualTo(Recordings.read(call.recording()));
				})
				.verifyComplete();
		StepVerifier.create(get(call.url()).exchangeToMono(response -> Mono.just(response.cookies())))
				.assertNext(cookies -> assertThat(cookies).isEmpty())
				.verifyComplete();
	}

	@ParameterizedTest
	@FieldSource("POSTS")
	void aRecordedFormIsAnsweredWithItsRecording(FormCall call) {
		StepVerifier.create(platform.post().uri(call.url()).body(BodyInserters.fromFormData(call.form()))
						.retrieve().toEntity(String.class).map(ResponseEntity::getBody))
				.expectNext(Recordings.read(call.recording()))
				.verifyComplete();
	}

	@Test
	void googlesRevokeUrlIsAnsweredWithTheRevokedAnswer() {
		StepVerifier.create(platform.post().uri("https://oauth2.googleapis.com/revoke?token=a-token")
						.retrieve().bodyToMono(String.class))
				.expectNext(Recordings.read("youtube/oauth-revoked.json"))
				.verifyComplete();
	}

	@ParameterizedTest
	@FieldSource("UNRECORDED")
	void aRequestNoRecordingWasCapturedForFailsNamingIt(String url) {
		StepVerifier.create(get(url).retrieve().bodyToMono(String.class))
				.expectErrorSatisfies(failure -> assertThat(failure)
						.isInstanceOf(NoRecordingException.class)
						.hasMessageStartingWith("No recording for GET " + url.substring(0, url.indexOf('?'))))
				.verify(Duration.ofSeconds(5));
	}

	@Test
	void aStreamedBodyIsTakenInBeforeTheAnswer() {
		StepVerifier.create(platform.post().uri("https://oauth2.googleapis.com/revoke?token=a-token")
						.contentType(MediaType.APPLICATION_NDJSON)
						.body(Flux.just(Map.of("a", 1), Map.of("b", 2)), Map.class)
						.retrieve().bodyToMono(String.class))
				.expectNext(Recordings.read("youtube/oauth-revoked.json"))
				.verifyComplete();
	}

	@ParameterizedTest
	@FieldSource("UNRECORDED_FORMS")
	void aFormNoRecordingWasCapturedForFailsNamingIt(FormCall call) {
		StepVerifier.create(platform.post().uri(call.url()).body(BodyInserters.fromFormData(call.form()))
						.retrieve().bodyToMono(String.class))
				.expectErrorSatisfies(failure -> assertThat(failure)
						.hasMessage("No recording for POST " + call.url() + NoRecordingException.WHAT_TO_DO))
				.verify(Duration.ofSeconds(5));
	}

	@Test
	void theNewestRecordedPostIsPublishedADayBeforeNow() {
		WebClient platformToday = recordedAt(Clock.fixed(Instant.parse("2026-12-19T12:00:00Z"), ZoneOffset.UTC));

		StepVerifier.create(get(platformToday, GRAPH + "/" + OUR_DISCOVERY_ACCOUNT
						+ "?fields=business_discovery.username(nba){id,username}").retrieve().bodyToMono(String.class))
				.expectNext(Recordings.read("instagram/business-discovery-page-1.json")
						.replace("2025-12-31T22:15:00+0000", "2026-12-18T12:00:00+0000")
						.replace("2025-12-29T17:40:00+0000", "2026-12-16T07:25:00+0000")
						.replace("2025-12-25T03:05:00+0000", "2026-12-11T16:50:00+0000"))
				.verifyComplete();
	}

	@Test
	void everyRecordedDateTimeMovesByTheSameOffset() {
		WebClient platformToday = recordedAt(Clock.fixed(Instant.parse("2026-12-19T12:00:00.750Z"), ZoneOffset.UTC));

		StepVerifier.create(get(platformToday, YOUTUBE + "/playlistItems?part=contentDetails&playlistId=" + NBA_UPLOADS
						+ "&maxResults=50").retrieve().bodyToMono(String.class))
				.expectNext(Recordings.read("youtube/playlist-items-page-1.json")
						.replace("2025-12-31T18:00:05Z", "2026-12-18T07:45:05Z")
						.replace("2025-12-28T02:15:00Z", "2026-12-14T16:00:00Z"))
				.verifyComplete();
	}

	@Test
	void theMessageMasksTheTokenInTheAddress() {
		StepVerifier.create(get(GRAPH + "/12345?fields=id&access_token=EAAB-real-token").retrieve()
						.bodyToMono(String.class))
				.expectErrorSatisfies(failure -> {
					assertThat(failure.getMessage().contains("EAAB-real-token")).isFalse();
					assertThat(failure)
							.hasMessage("No recording for GET " + GRAPH + "/12345?fields=id&access_token=****"
									+ NoRecordingException.WHAT_TO_DO);
				})
				.verify(Duration.ofSeconds(5));
	}

	/** Query values as URI variables, as the app's clients pass them, so they are encoded alike (@NBA as %40NBA). */
	private WebClient.RequestHeadersSpec<?> get(String url) {
		return get(platform, url);
	}

	private static WebClient.RequestHeadersSpec<?> get(WebClient platform, String url) {
		int queryStart = url.indexOf('?');
		if (queryStart < 0) {
			return platform.get().uri(url);
		}
		StringBuilder template = new StringBuilder(url.substring(0, queryStart + 1));
		Map<String, String> values = new LinkedHashMap<>();
		for (String pair : url.substring(queryStart + 1).split("&")) {
			int equals = pair.indexOf('=');
			String variable = "q" + values.size();
			template.append(values.isEmpty() ? "" : "&").append(pair, 0, equals).append("={").append(variable)
					.append('}');
			values.put(variable, pair.substring(equals + 1));
		}
		return platform.get().uri(template.toString(), values);
	}

	private static MultiValueMap<String, String> form(String... namesAndValues) {
		MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
		for (int name = 0; name < namesAndValues.length; name += 2) {
			form.add(namesAndValues[name], namesAndValues[name + 1]);
		}
		return form;
	}

	private static WebClient recordedAt(Clock clock) {
		return WebClient.builder()
				.exchangeFunction(ExchangeFunctions.create(new RecordedResponsesConnector(clock)))
				.build();
	}

}
