package com.harvester.socialmediaharvester.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;

/**
 * The database each profile's YAML file names, also bound and validated before startup by
 * {@link EnvironmentProfile#checkActive}. The login beside it is left out, so it never reaches a toString.
 */
@Validated
@ConfigurationProperties(DatabaseProperties.PREFIX)
public record DatabaseProperties(@NotBlank String host, @Positive int port, @NotBlank String name) {

	public static final String PREFIX = "harvester.db";
}
