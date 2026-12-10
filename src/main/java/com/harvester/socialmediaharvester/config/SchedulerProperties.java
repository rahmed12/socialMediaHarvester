package com.harvester.socialmediaharvester.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.constraints.Positive;

/**
 * The scheduler that queues due Collection Runs and claims them from the queue.
 *
 * @param enabled whether this app instance runs the scheduler; tests drive it by hand instead
 * @param wakeUpIntervalSeconds how often it queues due runs and claims what may start
 * @param missedAfterMinutes how late a run time may be found before it counts as missed while the app was down,
 * and is skipped
 * @param staleRunAfterHours how long a run may stay running before it counts as lost with a stopped instance and
 * ends Failed
 */
@ConfigurationProperties(SchedulerProperties.PREFIX)
@Validated
public record SchedulerProperties(boolean enabled, @Positive int wakeUpIntervalSeconds,
		@Positive int missedAfterMinutes, @Positive int staleRunAfterHours) {

	public static final String PREFIX = "harvester.scheduler";

	public Duration wakeUpInterval() {
		return Duration.ofSeconds(wakeUpIntervalSeconds);
	}

	public Duration missedAfter() {
		return Duration.ofMinutes(missedAfterMinutes);
	}

	public Duration staleRunAfter() {
		return Duration.ofHours(staleRunAfterHours);
	}
}
