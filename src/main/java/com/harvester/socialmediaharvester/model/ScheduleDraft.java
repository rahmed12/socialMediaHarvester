package com.harvester.socialmediaharvester.model;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;

/**
 * A Collection Schedule as an Admin entered it, not yet checked: UTC times as {@code HH:mm} and one day rule with the
 * fields of every kind. {@code service.CollectionScheduleService} turns it into a {@link CollectionSchedule} or
 * refuses it.
 */
public record ScheduleDraft(List<String> times, DayRuleKind dayRule, List<DayOfWeek> weekdays,
		List<Integer> monthDays, Integer everyDays, LocalDate startDate) {
}
