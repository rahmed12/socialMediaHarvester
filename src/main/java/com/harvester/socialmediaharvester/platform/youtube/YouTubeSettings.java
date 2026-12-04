package com.harvester.socialmediaharvester.platform.youtube;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import com.harvester.socialmediaharvester.client.PlatformCalls;
import com.harvester.socialmediaharvester.model.NormalizerMapping;
import com.harvester.socialmediaharvester.model.Secret;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/**
 * YouTube's settings file, {@code platforms/youtube.yml}, the same in every environment.
 *
 * @param enabled whether YouTube is switched on
 * @param baseUrl the YouTube Data API v3 base URL; tests point it at the stub server
 * @param apiKey the System Credential for Public Data, from {@value #API_KEY_VARIABLE}; needed only once YouTube is
 *        asked something with it, so blank or missing until then
 * @param defaultTrackingWindowDays how many days back a Collection Run looks
 * @param normalizer where the Normalizer finds each fixed field in YouTube's Raw Payloads
 * @param calls each Data API call's timeout and how often a temporary failure is retried
 * @param rateLimit YouTube's daily units and the share of them held back for Manual Runs
 */
@ConfigurationProperties(YouTubeSettings.PREFIX)
@Validated
public record YouTubeSettings(boolean enabled, @NotBlank String baseUrl, Secret apiKey,
		@Positive int defaultTrackingWindowDays, @NotNull NormalizerMapping normalizer,
		@NotNull @Valid PlatformCalls calls, @NotNull @Valid RateLimit rateLimit) {

	public static final String PREFIX = "harvester.platforms.youtube";

	/** The variable holding the YouTube Data API key. */
	public static final String API_KEY_VARIABLE = "PLATFORM_SEC_YT_API_KEY";

	boolean hasApiKey() {
		return apiKey != null && apiKey.reveal() != null && !apiKey.reveal().isBlank();
	}

	/**
	 * @param dailyCap the units YouTube allows the project per day
	 * @param reservePercent the share of the daily cap only Manual Runs may use
	 */
	public record RateLimit(@Positive int dailyCap, @Min(0) @Max(100) int reservePercent) {
	}
}
