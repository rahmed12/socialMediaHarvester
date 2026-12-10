package com.harvester.socialmediaharvester.platform.instagram;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import com.harvester.socialmediaharvester.model.CollectionSchedule;
import com.harvester.socialmediaharvester.model.DayRule;
import com.harvester.socialmediaharvester.model.DayRuleKind;
import com.harvester.socialmediaharvester.model.PlatformScheduling;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/**
 * How Instagram's Collection Runs are scheduled, from {@code platforms/instagram.yml}.
 *
 * @param defaultSchedule the Collection Schedule a new Instagram Handle gets
 * @param maxParallelRuns how many Instagram runs may run at once; left empty for no limit
 * @param slotLengthMinutes the slots slot staggering cuts Instagram's day into (ADR 0008)
 */
@ConfigurationProperties(InstagramSchedulingSettings.PREFIX)
@Validated
public record InstagramSchedulingSettings(@NotNull @Valid DefaultSchedule defaultSchedule,
		@Positive Integer maxParallelRuns, @NotNull @Positive Integer slotLengthMinutes) {

	public static final String PREFIX = InstagramSettings.PREFIX + ".scheduling";

	/** UTC times plus one day rule; only the fields of that rule's kind are read. */
	public record DefaultSchedule(@NotEmpty List<LocalTime> times, @NotNull DayRuleKind dayRule,
			List<DayOfWeek> weekdays, List<Integer> monthDays, Integer everyDays, LocalDate startDate) {
	}

	PlatformScheduling toScheduling() {
		DayRule dayRule = DayRule.of(defaultSchedule.dayRule(), defaultSchedule.weekdays(),
				defaultSchedule.monthDays(), defaultSchedule.everyDays(), defaultSchedule.startDate());
		return new PlatformScheduling(new CollectionSchedule(defaultSchedule.times(), dayRule), maxParallelRuns,
				slotLength());
	}

	/** The length of one slot. */
	Duration slotLength() {
		return Duration.ofMinutes(slotLengthMinutes);
	}
}
