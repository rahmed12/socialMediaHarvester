package com.harvester.socialmediaharvester.client.recorded;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.FieldSource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.client.ExchangeFunctions;
import org.springframework.web.reactive.function.client.WebClient;

import com.harvester.socialmediaharvester.exception.NoRecordingException;

import reactor.test.StepVerifier;

/** Each request a Platform client makes in the {@code local} profile is answered from its one recording. */
class RecordedResponsesConnectorTest {

	private static final String YOUTUBE = "https://www.googleapis.com/youtube/v3";
	private static final String GRAPH = "https://graph.facebook.com/v27.0";
	private static final String NBA_CHANNEL = "UCWJ2lWNubArHWmf3FIHbfcQ";
	private static final String NBA_UPLOADS = "UUWJ2lWNubArHWmf3FIHbfcQ";
	private static final String OUR_DISCOVERY_ACCOUNT = "17841400000000001";
	private static final String TEST_PAGE = "109876543210987";

	/** One request, as the app's client sends it, and the recording that answers it with this status. */
	record Call(String url, String recording, int status) {

		@Override
		public String toString() {
			return url + " -> " + recording;
		}
	}

	static final List<Call> GETS = List.of(
			new Call(YOUTUBE + "/channels?part=id&forHandle=@NBA", "youtube/channels-for-handle-known.json", 200),
			new Call(YOUTUBE + "/channels?part=id&forHandle=@no-such-handle-anywhere",
					"youtube/channels-for-handle-unknown.json", 200),
			new Call(YOUTUBE + "/channels?part=snippet,statistics,contentDetails&id=" + NBA_CHANNEL,
					"youtube/channels-by-id.json", 200),
			new Call(YOUTUBE + "/channels?part=snippet&mine=true&maxResults=50", "youtube/channels-mine.json", 200),
			new Call(YOUTUBE + "/playlistItems?part=contentDetails&playlistId=" + NBA_UPLOADS + "&maxResults=50",
					"youtube/playlist-items-page-1.json", 200),
			new Call(YOUTUBE + "/playlistItems?part=contentDetails&playlistId=" + NBA_UPLOADS
					+ "&maxResults=50&pageToken=EAAaBlBUOkNBSQ", "youtube/playlist-items-page-2.json", 200),
			new Call(YOUTUBE + "/videos?part=snippet,statistics,contentDetails&id=Xq8VlTnD2aA,Lw3pQmZ7cFo",
					"youtube/videos.json", 200),
			new Call("https://youtubeanalytics.googleapis.com/v2/reports?ids=channel==MINE&filters=video==Xq8VlTnD2aA",
					"youtube/analytics-video-report.json", 200),
			new Call("https://openidconnect.googleapis.com/v1/userinfo", "youtube/oauth-userinfo.json", 200),
			new Call(GRAPH + "/me/accounts?fields=name,instagram_business_account&limit=100",
					"instagram/me-accounts-discovery-ours.json", 200),
			new Call(GRAPH + "/" + OUR_DISCOVERY_ACCOUNT + "?fields=business_discovery.username(nba){id}",
					"instagram/business-discovery-lookup-known.json", 200),
			new Call(GRAPH + "/" + OUR_DISCOVERY_ACCOUNT + "?fields=business_discovery.username(nobody){id}",
					"instagram/error-unknown-username.json", 400),
			new Call(GRAPH + "/" + OUR_DISCOVERY_ACCOUNT + "?fields=business_discovery.username(nba)"
					+ "{id,username,name,followers_count,media_count,media.limit(50){id,caption}}",
					"instagram/business-discovery-page-1.json", 200),
			new Call(GRAPH + "/" + OUR_DISCOVERY_ACCOUNT + "?fields=business_discovery.username(nba)"
					+ "{media.after(QVFIUmlfY0h3OGtkS0JZAWE9xbEtLRmVJWXBqbVVnZAG5SV0F0ZAkxPdG1sZAnNn).limit(50){id}}",
					"instagram/business-discovery-page-2.json", 200),
			new Call(GRAPH + "/me/accounts?fields=id,name,access_token&limit=100", "facebook/me-accounts.json", 200),
			new Call(GRAPH + "/" + TEST_PAGE + "?fields=id,name,username,link,followers_count,fan_count",
					"facebook/page.json", 200),
			new Call(GRAPH + "/" + TEST_PAGE + "/feed?fields=id,message&limit=25&since=1765000000",
					"facebook/feed-page-1.json", 200),
			new Call(GRAPH + "/" + TEST_PAGE + "/feed?fields=id,message&limit=25&after=QVFIUjFlZAEJ1N0ZAfYWZAhZA2Vy"
					+ "&since=1765000000", "facebook/feed-page-2.json", 200),
			new Call(GRAPH + "/" + TEST_PAGE + "/video_reels?fields=id&limit=25", "facebook/reels-page-1.json", 200));

	private final WebClient platform = WebClient.builder()
			.exchangeFunction(ExchangeFunctions.create(new RecordedResponsesConnector()))
			.build();

	@ParameterizedTest
	@FieldSource("GETS")
	void aRecordedRequestIsAnsweredWithItsRecording(Call call) {
		StepVerifier.create(get(call.url()).exchangeToMono(response -> response.toEntity(String.class)))
				.assertNext(answer -> {
					assertThat(answer.getStatusCode().value()).isEqualTo(call.status());
					assertThat(answer.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
					assertThat(answer.getBody()).isEqualTo(recording(call.recording()));
				})
				.verifyComplete();
	}

	@Test
	void googlesTokenUrlIsAnsweredWithTheGrantedToken() {
		StepVerifier.create(platform.post().uri("https://oauth2.googleapis.com/token")
						.body(BodyInserters.fromFormData("grant_type", "authorization_code").with("code", "a-code"))
						.retrieve().toEntity(String.class).map(ResponseEntity::getBody))
				.expectNext(recording("youtube/oauth-token-granted.json"))
				.verifyComplete();
	}

	@Test
	void googlesRevokeUrlIsAnsweredWithTheRevokedAnswer() {
		StepVerifier.create(platform.post().uri("https://oauth2.googleapis.com/revoke?token=a-token")
						.retrieve().bodyToMono(String.class))
				.expectNext(recording("youtube/oauth-revoked.json"))
				.verifyComplete();
	}

	@Test
	void aRequestWithNoRecordingFailsNamingIt() {
		StepVerifier.create(get(YOUTUBE + "/search?part=snippet&q=nba").retrieve()
						.bodyToMono(String.class))
				.expectErrorSatisfies(failure -> assertThat(failure)
						.isInstanceOf(NoRecordingException.class)
						.hasMessage("No recording for GET " + YOUTUBE + "/search?part=snippet&q=nba"))
				.verify(Duration.ofSeconds(5));
	}

	@Test
	void aPageNoRecordingFollowsFailsInsteadOfRepeatingTheFirst() {
		StepVerifier.create(get(YOUTUBE + "/playlistItems?part=contentDetails&playlistId="
						+ NBA_UPLOADS + "&maxResults=50&pageToken=EAAaBlBUOkNBUQ").retrieve().bodyToMono(String.class))
				.expectError(NoRecordingException.class)
				.verify(Duration.ofSeconds(5));
	}

	@Test
	void theMessageMasksTheTokenInTheAddress() {
		StepVerifier.create(get(GRAPH + "/12345?fields=id&access_token=EAAB-real-token").retrieve()
						.bodyToMono(String.class))
				.expectErrorSatisfies(failure -> {
					assertThat(failure.getMessage().contains("EAAB-real-token")).isFalse();
					assertThat(failure)
							.hasMessage("No recording for GET " + GRAPH + "/12345?fields=id&access_token=****");
				})
				.verify(Duration.ofSeconds(5));
	}

	/**
	 * {@code GET url}, its query values passed as URI variables as the app's clients pass them, so they arrive
	 * encoded the same way ({@code @NBA} as {@code %40NBA}).
	 */
	private WebClient.RequestHeadersSpec<?> get(String url) {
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

	private static String recording(String name) {
		try (InputStream body = RecordedResponsesConnectorTest.class.getClassLoader()
				.getResourceAsStream("platform-responses/" + name)) {
			assertThat(body).as(name).isNotNull();
			return new String(body.readAllBytes(), StandardCharsets.UTF_8);
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}
}
