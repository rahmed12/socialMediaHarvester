package com.harvester.socialmediaharvester.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.constraints.NotNull;

/**
 * How Collection Runs keep Authorizations working.
 *
 * @param refreshMargin a run refreshes the owner's access token first when it expires within this margin
 */
@Validated
@ConfigurationProperties(AuthorizationProperties.PREFIX)
public record AuthorizationProperties(@NotNull Duration refreshMargin) {

	public static final String PREFIX = "harvester.authorizations";
}
