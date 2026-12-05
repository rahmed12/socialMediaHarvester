package com.harvester.socialmediaharvester.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.constraints.Positive;

/**
 * The Collection Runs screen.
 *
 * @param recentRuns how many of the latest runs it lists below the queue
 */
@Validated
@ConfigurationProperties(CollectionRunsScreenProperties.PREFIX)
public record CollectionRunsScreenProperties(@Positive int recentRuns) {

	public static final String PREFIX = "harvester.collection-runs-screen";
}
