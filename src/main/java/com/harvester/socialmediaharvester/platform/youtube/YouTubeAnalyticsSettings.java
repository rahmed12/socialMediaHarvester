package com.harvester.socialmediaharvester.platform.youtube;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/**
 * The YouTube Analytics API, where an Authorized Handle's Private Data comes from, in {@code platforms/youtube.yml}.
 *
 * @param baseUrl the YouTube Analytics API v2 base URL; tests point it at the stub server
 * @param rateLimit the Analytics API's own daily queries, counted in their own quota bucket
 * @param videosPerReport how many videos one report asks about
 */
@ConfigurationProperties(YouTubeAnalyticsSettings.PREFIX)
@Validated
public record YouTubeAnalyticsSettings(@NotBlank String baseUrl, @NotNull @Valid YouTubeSettings.RateLimit rateLimit,
		@Positive int videosPerReport) {

	public static final String PREFIX = YouTubeSettings.PREFIX + ".analytics";
}
