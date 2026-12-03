package com.harvester.socialmediaharvester.dto;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import com.harvester.socialmediaharvester.model.DayRuleKind;

/**
 * A Handle's Schedule tab: UTC times as {@code HH:mm}, the day rule (only its own fields are set), the Tracking
 * Window and the next run, {@code null} when the Handle gets no scheduled runs. {@code gapLongerThanTrackingWindow}
 * warns that Posts published in the longest gap between runs will be missed.
 */
public record ScheduleResponse(List<String> times, DayRuleKind dayRule, List<DayOfWeek> weekdays,
		List<Integer> monthDays, Integer everyDays, LocalDate startDate, int trackingWindowDays, Instant nextRunAt,
		long longestGapHours, boolean gapLongerThanTrackingWindow) {
}
