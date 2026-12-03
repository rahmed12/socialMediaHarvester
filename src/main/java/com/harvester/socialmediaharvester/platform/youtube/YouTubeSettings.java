package com.harvester.socialmediaharvester.platform.youtube;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import com.harvester.socialmediaharvester.model.Secret;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * YouTube's settings file, {@code platforms/youtube.yml}, the same in every environment.
 *
 * @param enabled whether YouTube is switched on
 * @param baseUrl the YouTube Data API v3 base URL; tests point it at the stub server
 * @param apiKey the System Credential for Public Data, from {@code PLATFORM_SEC_YT_API_KEY}
 */
@ConfigurationProperties(YouTubeSettings.PREFIX)
@Validated
public record YouTubeSettings(boolean enabled, @NotBlank String baseUrl, @NotNull Secret apiKey) {

	public static final String PREFIX = "harvester.platforms.youtube";
}
