package com.harvester.socialmediaharvester.platform.facebook;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import com.harvester.socialmediaharvester.client.MetaGraphApi;
import com.harvester.socialmediaharvester.client.PlatformCalls;
import com.harvester.socialmediaharvester.model.NormalizerMapping;
import com.harvester.socialmediaharvester.model.ReportedRateLimit;
import com.harvester.socialmediaharvester.model.Secret;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/**
 * Facebook's settings file, {@code platforms/facebook.yml}, the same in every environment. The System User token (a
 * System Credential) is needed only once Facebook is asked something, so {@link FacebookGraphApi} checks it is
 * present and names the variable when it is not.
 *
 * @param enabled whether Facebook is switched on
 * @param baseUrl the Meta Graph API base URL, without the version; tests point it at the stub server
 * @param apiVersion the Graph API version every call names, such as {@code v27.0}
 * @param systemUserToken the System User token, from {@value MetaGraphApi#SYSTEM_USER_TOKEN_VARIABLE}; it lists our
 *        own Pages with their Page tokens, and reads other Pages once Page Public Content Access is approved
 * @param appSecret the Meta app secret, from {@value MetaGraphApi#APP_SECRET_VARIABLE}; when set, every call carries
 *        the {@code appsecret_proof} Meta checks the token against
 * @param publicPagesEnabled {@code facebook.public-pages-enabled}: whether Pages we don't own may be added and read,
 *        which needs Meta's Page Public Content Access; off until Meta approves it
 * @param pageSize how many Posts one feed or Reels call reads, at most 100
 * @param defaultTrackingWindowDays how many days back a Collection Run looks
 * @param normalizer where the Normalizer finds each fixed field in Facebook's Raw Payloads
 * @param calls each Graph API call's timeout and how often a temporary failure is retried
 * @param rateLimit Meta's reported Rate Limit, shared with Instagram, and when runs pause on it
 */
@ConfigurationProperties(FacebookSettings.PREFIX)
@Validated
public record FacebookSettings(boolean enabled, @NotBlank String baseUrl, @NotBlank String apiVersion,
		Secret systemUserToken, Secret appSecret, boolean publicPagesEnabled, @Positive @Max(100) int pageSize,
		@Positive int defaultTrackingWindowDays, @NotNull NormalizerMapping normalizer,
		@NotNull @Valid PlatformCalls calls, @NotNull @Valid ReportedRateLimit rateLimit) {

	public static final String PREFIX = "harvester.platforms.facebook";

	/** How the public-pages flag is named where people meet it: the spec, the Rate Limits screen, messages. */
	static final String PUBLIC_PAGES_FLAG = "facebook.public-pages-enabled";

	boolean hasSystemCredential() {
		return systemUserToken != null && systemUserToken.reveal() != null && !systemUserToken.reveal().isBlank();
	}
}
