package com.harvester.socialmediaharvester.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.constraints.NotNull;

/**
 * How Authorizations are kept working, and ended.
 *
 * @param refreshMargin a run refreshes the owner's access token first when it expires within this margin
 * @param expiryCheckInterval how often the timer makes Revoked the Expired Authorizations whose Platform's
 *        Expired-to-Revoked days have passed without a Reconnect
 * @param expiryTimerEnabled whether that timer runs; tests switch it off and call
 *        {@code AuthorizationService.revokeLongExpired()} themselves
 */
@Validated
@ConfigurationProperties(AuthorizationProperties.PREFIX)
public record AuthorizationProperties(@NotNull Duration refreshMargin, @NotNull Duration expiryCheckInterval,
		boolean expiryTimerEnabled) {

	public static final String PREFIX = "harvester.authorizations";
}
