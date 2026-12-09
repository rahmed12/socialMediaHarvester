package com.harvester.socialmediaharvester.dto;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import com.harvester.socialmediaharvester.model.DayRuleKind;

/**
 * A Handle's Schedule tab: UTC times as {@code HH:mm} after slot staggering, only the day rule's own fields set,
 * {@code nextRunAt} {@code null} with no scheduled runs. {@code pushedTimes} moved to a later slot with room.
 */
public record ScheduleResponse(List<String> times, DayRuleKind dayRule, List<DayOfWeek> weekdays,
		List<Integer> monthDays, Integer everyDays, LocalDate startDate, int trackingWindowDays, Instant nextRunAt,
		long longestGapHours, boolean gapLongerThanTrackingWindow, List<PushedTime> pushedTimes) {

	/** A time entered ({@code HH:mm}) that runs at a later slot's time. */
	public record PushedTime(String requested, String assigned, Instant pushedAt) {
	}
}
