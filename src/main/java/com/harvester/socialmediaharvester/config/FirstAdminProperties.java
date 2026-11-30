package com.harvester.socialmediaharvester.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotNull;

/**
 * The Admin created when the database has no user accounts yet. Email and password are required
 * only then, so {@code FirstAdminService} checks they are present; a supplied email is always validated.
 */
@Validated
@ConfigurationProperties(FirstAdminProperties.PREFIX)
public record FirstAdminProperties(@Email String email, String password, @NotNull Duration startupTimeout) {

	public static final String PREFIX = "harvester.first-admin";

	@Override
	public String toString() {
		return "FirstAdminProperties[email=" + email + ", password=****, startupTimeout=" + startupTimeout + "]";
	}
}
