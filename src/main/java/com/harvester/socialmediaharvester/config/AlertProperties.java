package com.harvester.socialmediaharvester.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;

/**
 * Alerts (#43).
 *
 * @param checkIntervalMillis how often the timer looks for problems, raising and closing alerts
 * @param timerEnabled whether the timer runs; tests switch it off and check themselves
 * @param purgeOverdueAfterHours how long after its due time a purge with no record of starting counts as missed
 * @param purgeRunningTooLongAfterHours how long a purge may stay recorded running before it counts as failed
 * (instance died)
 * @param shownClosed how many of the latest closed alerts the Alerts screen shows
 * @param mailFrom the sender of the Admins' emails
 * @param staleAfterGaps times its longest gap between run times an active Handle may go uncompleted before it is stale
 * @param purgeDueTimesChecked how many of the latest purge due times the purge alerts look at
 */
@Validated
@ConfigurationProperties(AlertProperties.PREFIX)
public record AlertProperties(@Positive long checkIntervalMillis, boolean timerEnabled,
		@Positive int purgeOverdueAfterHours, @Positive int purgeRunningTooLongAfterHours, @Positive int shownClosed,
		@NotBlank @Email String mailFrom, @Positive int staleAfterGaps, @Positive int purgeDueTimesChecked) {

	public static final String PREFIX = "harvester.alerts";

	public Duration checkInterval() {
		return Duration.ofMillis(checkIntervalMillis);
	}

	public Duration purgeOverdueAfter() {
		return Duration.ofHours(purgeOverdueAfterHours);
	}

	public Duration purgeRunningTooLongAfter() {
		return Duration.ofHours(purgeRunningTooLongAfterHours);
	}
}
