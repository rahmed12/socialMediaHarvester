package com.harvester.socialmediaharvester.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

/**
 * How Authorizations are kept working, and ended.
 *
 * @param refreshMarginMinutes a run refreshes the owner's access token first when it expires within this margin
 * @param expiryCheckIntervalMillis how often the timer revokes Expired Authorizations past their Revoked days
 * @param expiryTimerEnabled whether that timer runs; tests switch it off and call {@code revokeLongExpired()} instead
 */
@Validated
@ConfigurationProperties(AuthorizationProperties.PREFIX)
public record AuthorizationProperties(@PositiveOrZero int refreshMarginMinutes,
		@Positive long expiryCheckIntervalMillis, boolean expiryTimerEnabled) {

	public static final String PREFIX = "harvester.authorizations";

	public Duration refreshMargin() {
		return Duration.ofMinutes(refreshMarginMinutes);
	}

	public Duration expiryCheckInterval() {
		return Duration.ofMillis(expiryCheckIntervalMillis);
	}
}
