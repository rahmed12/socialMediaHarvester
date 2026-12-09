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
 * @param publicUrl the app's address for owners; register {@code <publicUrl>/connect/callback/<platform key>} with each
 */
@Validated
@ConfigurationProperties(ConnectProperties.PREFIX)
public record ConnectProperties(@NotNull Duration linkLifetime, @NotBlank String publicUrl) {

	public static final String PREFIX = "harvester.connect";
}
