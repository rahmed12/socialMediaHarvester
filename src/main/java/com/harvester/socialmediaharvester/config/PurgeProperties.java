package com.harvester.socialmediaharvester.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;

/**
 * The daily purge (ADR 0009). Each Platform's retention numbers are in its own settings file.
 *
 * @param hourUtc the UTC hour the purge is due each day
 * @param batchSize how many rows one delete statement removes at most
 * @param checkIntervalMillis how often the timer checks whether the purge is due
 * @param timerEnabled whether the timer runs; tests switch it off and check the purge themselves
 * @param shownLogEntries how many of the latest Deletion Log entries the purge screen shows
 * @param shownRuns how many of the latest purge due times the purge screen shows
 */
@Validated
@ConfigurationProperties(PurgeProperties.PREFIX)
public record PurgeProperties(@Min(0) @Max(23) int hourUtc, @Positive int batchSize, @Positive long checkIntervalMillis,
		boolean timerEnabled, @Positive int shownLogEntries, @Positive int shownRuns) {

	public static final String PREFIX = "harvester.purge";

	public Duration checkInterval() {
		return Duration.ofMillis(checkIntervalMillis);
	}
}
