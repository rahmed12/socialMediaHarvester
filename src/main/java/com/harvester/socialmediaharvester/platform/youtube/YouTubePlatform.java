package com.harvester.socialmediaharvester.platform.youtube;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import com.harvester.socialmediaharvester.client.Platform;
import com.harvester.socialmediaharvester.client.PlatformHarvester;
import com.harvester.socialmediaharvester.client.PlatformLogin;
import com.harvester.socialmediaharvester.client.RateLimitCounter;
import com.harvester.socialmediaharvester.model.CountedRateLimit;
import com.harvester.socialmediaharvester.model.DataLabel;
import com.harvester.socialmediaharvester.model.DerivedMetricFields;
import com.harvester.socialmediaharvester.model.DerivedPostFields;
import com.harvester.socialmediaharvester.model.NormalizerMapping;
import com.harvester.socialmediaharvester.model.PlatformScheduling;
import com.harvester.socialmediaharvester.model.PostType;
import com.harvester.socialmediaharvester.model.Retention;

import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;

/**
 * The YouTube plug-in: the Data API v3 read with the API key (a System Credential), or with the owner's token for
 * an Authorized Handle, whose Private Data comes from the YouTube Analytics API.
 */
@Component
public class YouTubePlatform implements Platform {

	private static final Logger log = LoggerFactory.getLogger(YouTubePlatform.class);
	private static final String WATCH_URL = "https://www.youtube.com/watch?v=";
	private static final String QUOTA_BUCKET = "data-api";
	private static final ZoneId PACIFIC = ZoneId.of("America/Los_Angeles");
	private static final String WATCH_TIME_MINUTES = "estimatedMinutesWatched";
	private static final BigDecimal SECONDS_PER_MINUTE = BigDecimal.valueOf(60);

	private final YouTubeSettings settings;
	private final YouTubeAnalyticsSettings analyticsSettings;
	private final YouTubeDataApi dataApi;
	private final YouTubeHarvester harvester;
	private final YouTubeLogin login;
	private final PlatformScheduling scheduling;
	private final YouTubeRetentionSettings retention;

	public YouTubePlatform(YouTubeSettings settings, YouTubeAnalyticsSettings analyticsSettings,
			WebClient.Builder webClients, Clock clock, YouTubeLogin login, YouTubeSchedulingSettings scheduling,
			YouTubeRetentionSettings retention) {
		this.settings = settings;
		this.analyticsSettings = analyticsSettings;
		this.scheduling = scheduling.toScheduling();
		this.retention = retention;
		this.dataApi = new YouTubeDataApi(settings, webClients);
		YouTubeAnalyticsApi analyticsApi = new YouTubeAnalyticsApi(analyticsSettings, settings.calls(), webClients);
		this.harvester = new YouTubeHarvester(dataApi, analyticsApi, analyticsSettings.videosPerReport(), clock);
		this.login = login;
	}

	@Override
	public String key() {
		return "youtube";
	}

	@Override
	public String displayName() {
		return YouTubeDataApi.DISPLAY_NAME;
	}

	@Override
	public boolean enabled() {
		return settings.enabled();
	}

	/** Connect YouTube. */
	@Override
	public Optional<PlatformLogin> login() {
		return Optional.of(login);
	}

	/** {@code channels.list?forHandle}, 1 unit; YouTube accepts the name with or without its {@code @}. */
	@Override
	public Mono<String> lookUpAccountId(String handleName, RateLimitCounter rateLimit) {
		return dataApi.chargedList("channels", Map.of("part", "id", "forHandle", handleName),
				ChannelListResponse.class, null, rateLimit)
				.flatMap(response -> Mono.justOrEmpty(response.firstChannelId()));
	}

	/** The Data API's units, one quota bucket per Google Cloud project, which YouTube resets at midnight Pacific. */
	@Override
	public Optional<CountedRateLimit> countedRateLimit() {
		return Optional.of(new CountedRateLimit(QUOTA_BUCKET, settings.rateLimit().dailyCap(),
				settings.rateLimit().reservePercent(), PACIFIC));
	}

	/** The Data API's bucket, then the Analytics API's own, where an Authorized Handle's Private Data is charged. */
	@Override
	public List<CountedRateLimit> countedRateLimits() {
		YouTubeSettings.RateLimit analytics = analyticsSettings.rateLimit();
		return List.of(countedRateLimit().orElseThrow(), new CountedRateLimit(YouTubeAnalyticsApi.QUOTA_BUCKET,
				analytics.dailyCap(), analytics.reservePercent(), PACIFIC));
	}

	@Override
	public PlatformHarvester harvester() {
		return harvester;
	}

	@Override
	public int defaultTrackingWindowDays() {
		return settings.defaultTrackingWindowDays();
	}

	/**
	 * Plain Handles' data goes 30 days after its last fetch, and Unavailable Posts at once (ADR 0002, 0009). A Revoked
	 * Authorization's Private Data goes in the next purge (ADR 0005), and Authorized Handles' Frozen Posts get a
	 * Retention Refresh.
	 */
	@Override
	public Retention retention() {
		return new Retention(retention.rawPayloadDays(), retention.normalizedDataDays(), retention.plainHandleDays(),
				true, retention.expiredRevokedDays(), true, retention.retentionRefreshDays());
	}

	@Override
	public PlatformScheduling scheduling() {
		return scheduling;
	}

	@Override
	public NormalizerMapping normalizerMapping() {
		return settings.normalizer();
	}

	/**
	 * A video with {@code liveStreamingDetails} is {@code live} (a stream, past or present), any other is
	 * {@code video}; Shorts are not guessed from the duration. The duration is ISO-8601, such as {@code PT4M12S}.
	 */
	@Override
	public DerivedPostFields derivePostFields(JsonNode video) {
		PostType postType = video.path("liveStreamingDetails").isObject() ? PostType.LIVE : PostType.VIDEO;
		String id = video.path("id").asString(null);
		return new DerivedPostFields(postType, video.path("kind").asString(null), id == null ? null : WATCH_URL + id,
				durationSeconds(video.at("/contentDetails/duration"), id));
	}

	/** Analytics gives watch time in minutes only ({@code estimatedMinutesWatched}); a snapshot holds seconds. */
	@Override
	public DerivedMetricFields deriveMetricFields(JsonNode postPayload, DataLabel label) {
		if (label != DataLabel.PRIVATE) {
			return DerivedMetricFields.NONE;
		}
		JsonNode headers = postPayload.path("columnHeaders");
		for (int column = 0; column < headers.size(); column++) {
			if (WATCH_TIME_MINUTES.equals(headers.path(column).path("name").asString(null))) {
				JsonNode minutes = postPayload.path("rows").path(0).path(column);
				return minutes.isNumber()
						? new DerivedMetricFields(null, minutes.decimalValue().multiply(SECONDS_PER_MINUTE))
						: DerivedMetricFields.NONE;
			}
		}
		return DerivedMetricFields.NONE;
	}

	private static BigDecimal durationSeconds(JsonNode duration, String videoId) {
		if (!duration.isString()) {
			return null;
		}
		try {
			return BigDecimal.valueOf(Duration.parse(duration.stringValue()).toSeconds());
		}
		catch (DateTimeParseException ex) {
			log.warn("YouTube video {}: duration {} is not an ISO-8601 duration, left as not given", videoId,
					duration.stringValue());
			return null;
		}
	}

	/** The part of a {@code channels.list} answer the lookup reads; {@code items} is absent when nothing matched. */
	record ChannelListResponse(List<Channel> items) {

		String firstChannelId() {
			return items == null || items.isEmpty() ? null : items.getFirst().id();
		}
	}

	record Channel(String id) {
	}
}
