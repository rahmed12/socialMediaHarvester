package com.harvester.socialmediaharvester.dto;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;

import com.harvester.socialmediaharvester.model.DayRuleKind;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * A Collection Schedule to save: UTC times as {@code HH:mm} and one day rule. Only the fields of the rule's kind are
 * read: {@code weekdays} for WEEKDAYS, {@code monthDays} for MONTH_DAYS, {@code everyDays} and {@code startDate} for
 * EVERY_N_DAYS.
 */
public record ScheduleRequest(
		@NotEmpty @Size(max = 48) List<@NotNull @Pattern(regexp = "([01]\\d|2[0-3]):[0-5]\\d") String> times,
		@NotNull DayRuleKind dayRule, List<@NotNull DayOfWeek> weekdays, List<@NotNull Integer> monthDays,
		Integer everyDays, LocalDate startDate) {
}
