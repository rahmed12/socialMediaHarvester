package com.harvester.socialmediaharvester.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * Connect Links and the Platform Logins run through them.
 *
 * @param linkLifetime how long a new Connect Link stays usable
 * @param publicUrl the app's address as account owners reach it, such as {@code https://harvester.example.com};
 *        a Platform sends the owner back to {@code <publicUrl>/connect/callback/<platform key>}, which must be
 *        registered with the Platform
 */
@Validated
@ConfigurationProperties(ConnectProperties.PREFIX)
public record ConnectProperties(@NotNull Duration linkLifetime, @NotBlank String publicUrl) {

	public static final String PREFIX = "harvester.connect";
}
