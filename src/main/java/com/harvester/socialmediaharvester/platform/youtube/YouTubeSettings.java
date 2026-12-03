package com.harvester.socialmediaharvester.platform.youtube;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import com.harvester.socialmediaharvester.client.PlatformCalls;
import com.harvester.socialmediaharvester.model.NormalizerMapping;
import com.harvester.socialmediaharvester.model.Secret;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/**
 * YouTube's settings file, {@code platforms/youtube.yml}, the same in every environment.
 *
 * @param enabled whether YouTube is switched on
 * @param baseUrl the YouTube Data API v3 base URL; tests point it at the stub server
 * @param apiKey the System Credential for Public Data, from {@code PLATFORM_SEC_YT_API_KEY}
 * @param defaultTrackingWindowDays how many days back a Collection Run looks
 * @param normalizer where the Normalizer finds each fixed field in YouTube's Raw Payloads
 * @param calls each Data API call's timeout and how often a temporary failure is retried
 */
@ConfigurationProperties(YouTubeSettings.PREFIX)
@Validated
public record YouTubeSettings(boolean enabled, @NotBlank String baseUrl, @NotNull Secret apiKey,
		@Positive int defaultTrackingWindowDays, @NotNull NormalizerMapping normalizer,
		@NotNull @Valid PlatformCalls calls) {

	public static final String PREFIX = "harvester.platforms.youtube";
}
