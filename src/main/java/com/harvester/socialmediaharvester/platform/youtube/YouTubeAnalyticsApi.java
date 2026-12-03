package com.harvester.socialmediaharvester.platform.youtube;

import java.time.LocalDate;
import java.util.List;

import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientException;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import com.harvester.socialmediaharvester.exception.AuthorizationRejectedException;
import com.harvester.socialmediaharvester.exception.PlatformCallFailedException;
import com.harvester.socialmediaharvester.model.Secret;

import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;

/**
 * Calls to the YouTube Analytics API v2 with the owner's token: lifetime-to-date Private Data of a channel's videos,
 * one row per video. Every report costs one query of the Analytics API's own quota.
 */
class YouTubeAnalyticsApi {

	static final String VERSION = "v2";
	static final String QUOTA_BUCKET = "analytics-api";
	static final int REPORT_COST = 1;
	/**
	 * The metrics each report asks for, in this column order after the {@code video} column; the YAML mapping
	 * ({@code normalizer.private-metrics}) points at them by position.
	 */
	static final List<String> METRICS =
			List.of("views", "likes", "comments", "shares", "estimatedMinutesWatched", "averageViewDuration");
	/** Before YouTube's first video: a report from here on is lifetime-to-date. */
	private static final LocalDate LIFETIME_START = LocalDate.of(2005, 2, 14);

	private final WebClient analyticsApi;

	YouTubeAnalyticsApi(YouTubeAnalyticsSettings settings, WebClient.Builder webClients) {
		this.analyticsApi = webClients.clone().baseUrl(settings.baseUrl()).build();
	}

	/**
	 * {@code reports.query}: each video's lifetime totals up to {@code until}. Fails with
	 * {@link AuthorizationRejectedException} when YouTube refuses the owner's token, and with
	 * {@link PlatformCallFailedException} when it can't be reached or answers with another error.
	 */
	Mono<JsonNode> videoReport(String channelId, List<String> videoIds, LocalDate until, Secret ownerToken) {
		return analyticsApi.get()
				.uri(uri -> uri.path("/reports")
						.queryParam("ids", "{ids}")
						.queryParam("startDate", "{startDate}")
						.queryParam("endDate", "{endDate}")
						.queryParam("metrics", "{metrics}")
						.queryParam("dimensions", "video")
						.queryParam("filters", "{filters}")
						.build("channel==" + channelId, LIFETIME_START, until, String.join(",", METRICS),
								"video==" + String.join(",", videoIds)))
				.headers(headers -> headers.setBearerAuth(ownerToken.reveal()))
				.retrieve()
				.bodyToMono(JsonNode.class)
				.onErrorMap(WebClientResponseException.Unauthorized.class,
						rejected -> new AuthorizationRejectedException(YouTubeDataApi.DISPLAY_NAME))
				.onErrorMap(WebClientException.class,
						failure -> new PlatformCallFailedException(YouTubeDataApi.DISPLAY_NAME, failure));
	}
}
