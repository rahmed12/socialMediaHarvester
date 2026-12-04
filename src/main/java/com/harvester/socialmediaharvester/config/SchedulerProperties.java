package com.harvester.socialmediaharvester.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.constraints.NotNull;

/**
 * The scheduler that queues due Collection Runs and claims them from the queue.
 *
 * @param enabled whether this app instance runs the scheduler; tests drive it by hand instead
 * @param wakeUpInterval how often it queues due runs and claims what may start
 * @param missedAfter how late a run time may be found before it counts as missed while the app was down, and is
 *        skipped instead of run
 * @param staleRunAfter how long a run may stay running before it counts as lost with a stopped app instance and
 *        ends Failed
 */
@ConfigurationProperties(SchedulerProperties.PREFIX)
@Validated
public record SchedulerProperties(boolean enabled, @NotNull Duration wakeUpInterval, @NotNull Duration missedAfter,
		@NotNull Duration staleRunAfter) {

	public static final String PREFIX = "harvester.scheduler";
}
