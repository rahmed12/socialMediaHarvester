package com.harvester.socialmediaharvester.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/**
 * Alerts (#43).
 *
 * @param checkInterval how often the timer looks for problems, raising and closing alerts
 * @param timerEnabled whether the timer runs; tests switch it off and check themselves
 * @param purgeOverdueAfter how long after its due time a purge with no record of starting counts as missed
 * @param purgeRunningTooLongAfter how long a purge may stay recorded running before it counts as failed (instance died)
 * @param shownClosed how many of the latest closed alerts the Alerts screen shows
 * @param mailFrom the sender of the Admins' emails
 * @param staleAfterGaps times its longest gap between run times an active Handle may go uncompleted before it is stale
 * @param purgeDueTimesChecked how many of the latest purge due times the purge alerts look at
 */
@Validated
@ConfigurationProperties(AlertProperties.PREFIX)
public record AlertProperties(@NotNull Duration checkInterval, boolean timerEnabled,
		@NotNull Duration purgeOverdueAfter, @NotNull Duration purgeRunningTooLongAfter, @Positive int shownClosed,
		@NotBlank @Email String mailFrom, @Positive int staleAfterGaps, @Positive int purgeDueTimesChecked) {

	public static final String PREFIX = "harvester.alerts";
}
