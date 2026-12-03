package com.harvester.socialmediaharvester.platform.youtube;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.harvester.socialmediaharvester.exception.PlatformCallFailedException;
import com.harvester.socialmediaharvester.model.HarvestRequest;
import com.harvester.socialmediaharvester.model.HarvestedPayload;
import com.harvester.socialmediaharvester.support.FakeRateLimitCounter;
import com.harvester.socialmediaharvester.support.PlatformApiStub;

import mockwebserver3.MockResponse;
import mockwebserver3.RecordedRequest;
import reactor.test.StepVerifier;

/** What only YouTube does: the uploads playlist read newest-first, and statistics fetched 50 videos at a time. */
class YouTubeHarvesterTest {

	private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

	private final PlatformApiStub youTubeApi = new PlatformApiStub();

	private final YouTubePlatform youTube =
			YouTubeHarvesterContractTest.platformFor(youTubeApi, Clock.fixed(NOW, ZoneOffset.UTC));

	@AfterEach
	void stopStub() {
		youTubeApi.close();
	}

	@Test
	void readsTheChannelsUploadsPlaylistThenItsVideosWithTheApiKey() throws InterruptedException {
		youTubeApi.enqueueRecorded("youtube/channels-by-id.json");
		youTubeApi.enqueueRecorded("youtube/playlist-items-page-1.json");
		youTubeApi.enqueueRecorded("youtube/playlist-items-page-2.json");
		youTubeApi.enqueueRecorded("youtube/videos.json");

		StepVerifier.create(youTube.harvester().harvest(request(), FakeRateLimitCounter.unlimited()))
				.expectNextCount(1)
				.verifyComplete();

		RecordedRequest channel = youTubeApi.takeRequest();
		assertThat(channel.getUrl().encodedPath()).isEqualTo("/youtube/v3/channels");
		assertThat(channel.getUrl().queryParameter("id")).isEqualTo(YouTubeHarvesterContractTest.NBA_CHANNEL);
		assertThat("youtube-api-key-for-contract-test".equals(channel.getHeaders().get("X-goog-api-key")))
				.as("the API key is sent").isTrue();
		RecordedRequest firstPage = youTubeApi.takeRequest();
		assertThat(firstPage.getUrl().encodedPath()).isEqualTo("/youtube/v3/playlistItems");
		assertThat(firstPage.getUrl().queryParameter("playlistId")).isEqualTo("UUWJ2lWNubArHWmf3FIHbfcQ");
		assertThat(firstPage.getUrl().queryParameter("pageToken")).isNull();
		assertThat(youTubeApi.takeRequest().getUrl().queryParameter("pageToken")).isEqualTo("EAAaBlBUOkNBSQ");
		RecordedRequest videos = youTubeApi.takeRequest();
		assertThat(videos.getUrl().encodedPath()).isEqualTo("/youtube/v3/videos");
		assertThat(videos.getUrl().queryParameter("id")).isEqualTo("Xq8VlTnD2aA,Lw3pQmZ7cFo,Rt5nYb0kJeU");
		assertThat(videos.getUrl().queryParameter("part")).contains("statistics", "liveStreamingDetails");
	}

	@Test
	void fetchesStatisticsInBatchesOfFifty() throws InterruptedException {
		List<String> videoIds = IntStream.rangeClosed(1, 60).mapToObj(n -> "video%07d".formatted(n)).toList();
		youTubeApi.enqueueRecorded("youtube/channels-by-id.json");
		youTubeApi.enqueue(json(playlistPageWithoutNextPage(videoIds)));
		youTubeApi.enqueue(json("{\"kind\": \"youtube#videoListResponse\", \"items\": []}"));
		youTubeApi.enqueue(json("{\"kind\": \"youtube#videoListResponse\", \"items\": []}"));

		StepVerifier.create(youTube.harvester().harvest(request(), FakeRateLimitCounter.unlimited()))
				.expectNextCount(1)
				.verifyComplete();

		youTubeApi.takeRequest();
		youTubeApi.takeRequest();
		assertThat(youTubeApi.takeRequest().getUrl().queryParameter("id"))
				.isEqualTo(String.join(",", videoIds.subList(0, 50)));
		assertThat(youTubeApi.takeRequest().getUrl().queryParameter("id"))
				.isEqualTo(String.join(",", videoIds.subList(50, 60)));
	}

	@Test
	void asksForTrackedPostsTheUploadsPlaylistNoLongerListsInTheSameBatch() throws InterruptedException {
		queueTheNbaHarvest();
		HarvestRequest request = new HarvestRequest(YouTubeHarvesterContractTest.NBA_CHANNEL,
				NOW.minus(Duration.ofDays(14)), List.of("Rt5nYb0kJeU", "Dl7eTdV1dE0"));

		StepVerifier.create(youTube.harvester().harvest(request, FakeRateLimitCounter.unlimited()))
				.expectNextCount(1)
				.verifyComplete();

		youTubeApi.takeRequest();
		youTubeApi.takeRequest();
		youTubeApi.takeRequest();
		assertThat(youTubeApi.takeRequest().getUrl().queryParameter("id"))
				.isEqualTo("Xq8VlTnD2aA,Lw3pQmZ7cFo,Rt5nYb0kJeU,Dl7eTdV1dE0");
	}

	@Test
	void skipsAnUpcomingPremiereOrScheduledStream() {
		youTubeApi.enqueueRecorded("youtube/channels-by-id.json");
		youTubeApi.enqueueRecorded("youtube/playlist-items-page-1.json");
		youTubeApi.enqueueRecorded("youtube/playlist-items-page-2.json");
		youTubeApi.enqueueRecorded("youtube/videos.json",
				videos -> videos.replaceFirst("\"liveBroadcastContent\": \"none\"",
						"\"liveBroadcastContent\": \"upcoming\""));

		StepVerifier.create(youTube.harvester().harvest(request(), FakeRateLimitCounter.unlimited()))
				.assertNext(harvest -> {
					assertThat(harvest.posts()).extracting(HarvestedPayload::platformPostId)
							.containsExactly("Lw3pQmZ7cFo", "Rt5nYb0kJeU");
					assertThat(harvest.gone()).isEmpty();
				})
				.verifyComplete();
	}

	@Test
	void retriesACallThatTimesOut() {
		youTubeApi.enqueue(new MockResponse.Builder().code(200).addHeader("Content-Type", "application/json")
				.body("{}").headersDelay(3, TimeUnit.SECONDS).build());
		queueTheNbaHarvest();

		StepVerifier.create(youTube.harvester().harvest(request(), FakeRateLimitCounter.unlimited()))
				.assertNext(harvest -> assertThat(harvest.posts()).hasSize(3))
				.verifyComplete();
		assertThat(youTubeApi.requestsReceived()).isEqualTo(5);
	}

	@Test
	void failsWithoutTheApiKeyInItsMessageOnceTheRetriesAreUsedUp() {
		for (int attempt = 0; attempt <= YouTubeHarvesterContractTest.CALLS.maxRetries(); attempt++) {
			youTubeApi.enqueue(new MockResponse.Builder().code(503).body("{}").build());
		}

		StepVerifier.create(youTube.harvester().harvest(request(), FakeRateLimitCounter.unlimited()))
				.expectErrorSatisfies(failure -> {
					assertThat(failure).isInstanceOf(PlatformCallFailedException.class);
					assertThat(failure.toString().contains("youtube-api-key-for-contract-test")).isFalse();
					assertThat(String.valueOf(failure.getCause()).contains("youtube-api-key-for-contract-test"))
							.isFalse();
				})
				.verify();
		assertThat(youTubeApi.requestsReceived()).isEqualTo(YouTubeHarvesterContractTest.CALLS.maxRetries() + 1);
	}

	private void queueTheNbaHarvest() {
		youTubeApi.enqueueRecorded("youtube/channels-by-id.json");
		youTubeApi.enqueueRecorded("youtube/playlist-items-page-1.json");
		youTubeApi.enqueueRecorded("youtube/playlist-items-page-2.json");
		youTubeApi.enqueueRecorded("youtube/videos.json");
	}

	private static HarvestRequest request() {
		return new HarvestRequest(YouTubeHarvesterContractTest.NBA_CHANNEL, NOW.minus(Duration.ofDays(14)));
	}

	/** A last uploads-playlist page in the recorded shape, every video published an hour ago. */
	private static String playlistPageWithoutNextPage(List<String> videoIds) {
		String items = videoIds.stream()
				.map(id -> """
						{"kind": "youtube#playlistItem", "contentDetails": {"videoId": "%s",
						 "videoPublishedAt": "2025-12-31T23:00:00Z"}}""".formatted(id))
				.collect(Collectors.joining(","));
		return "{\"kind\": \"youtube#playlistItemListResponse\", \"items\": [" + items + "]}";
	}

	private static MockResponse json(String body) {
		return new MockResponse.Builder().code(200).addHeader("Content-Type", "application/json").body(body).build();
	}
}
