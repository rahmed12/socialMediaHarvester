package com.harvester.socialmediaharvester.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import com.harvester.socialmediaharvester.model.Secret;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Positive;

/**
 * The Admin created when the database has no user accounts yet; its password is a {@link Secret}.
 * Email, username and password are required only then, so {@code FirstAdminService} checks them.
 */
@Validated
@ConfigurationProperties(FirstAdminProperties.PREFIX)
public record FirstAdminProperties(@Email String email, String username, Secret password,
		@Positive int startupTimeoutMinutes) {

	public static final String PREFIX = "harvester.first-admin";

	public Duration startupTimeout() {
		return Duration.ofMinutes(startupTimeoutMinutes);
	}
}
