package com.harvester.socialmediaharvester.config;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;

/**
 * The database each profile's YAML file names under {@code harvester.db}, bound and validated at startup by
 * {@link EnvironmentProfile#checkActive}. The login beside it is left out, so it never reaches a toString.
 */
record DatabaseProperties(@NotBlank String host, @Positive int port, @NotBlank String name) {
}
