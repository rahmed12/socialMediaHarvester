package com.harvester.socialmediaharvester.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import com.harvester.socialmediaharvester.model.Secret;
import com.harvester.socialmediaharvester.model.Username;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

/**
 * The Admin created when the database has no user accounts yet; its password is a {@link Secret}. Required only then,
 * so {@code FirstAdminService} checks presence; a supplied email or username is checked here.
 */
@Validated
@ConfigurationProperties(FirstAdminProperties.PREFIX)
public record FirstAdminProperties(@Email String email,
		@Pattern(regexp = Username.PATTERN, message = "must be " + Username.RULES
				+ "; set HARVESTER_FIRST_ADMIN_USERNAME to one") String username,
		Secret password,
		@Positive int startupTimeoutMinutes) {

	public static final String PREFIX = "harvester.first-admin";

	public Duration startupTimeout() {
		return Duration.ofMinutes(startupTimeoutMinutes);
	}
}
