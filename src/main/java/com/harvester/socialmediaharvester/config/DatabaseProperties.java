package com.harvester.socialmediaharvester.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import com.harvester.socialmediaharvester.model.Secret;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;

/**
 * The database each profile's YAML file names, also bound and validated before startup by
 * {@link EnvironmentProfile#checkActive}. The password is held as a {@link Secret}, so it prints as {@code ****};
 * whether its variable is set is checked by {@link EnvironmentProfile}, which names the variable.
 */
@Validated
@ConfigurationProperties(DatabaseProperties.PREFIX)
public record DatabaseProperties(@NotBlank String host, @Positive int port, @NotBlank String name, Secret password) {

	public static final String PREFIX = "harvester.db";
}
