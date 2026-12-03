package com.harvester.socialmediaharvester.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

/** Run times of a Collection Schedule: UTC clock times on the days its day rule picks (ADR 0008). */
class CollectionScheduleTest {

	/** A Thursday. */
	private static final Instant NEW_YEAR = Instant.parse("2026-01-01T00:00:00Z");

	@Test
	void everyDayRunsAtEachTimeInTurn() {
		CollectionSchedule schedule = new CollectionSchedule(List.of(time("17:00"), time("01:00")),
				new DayRule.EveryDay());

		assertThat(schedule.nextAfter(NEW_YEAR)).contains(Instant.parse("2026-01-01T01:00:00Z"));
		assertThat(schedule.nextAfter(Instant.parse("2026-01-01T01:00:00Z")))
				.contains(Instant.parse("2026-01-01T17:00:00Z"));
		assertThat(schedule.nextAfter(Instant.parse("2026-01-01T17:30:00Z")))
				.contains(Instant.parse("2026-01-02T01:00:00Z"));
	}

	@Test
	void certainWeekdaysSkipTheOtherDays() {
		CollectionSchedule schedule = new CollectionSchedule(List.of(time("09:00")),
				new DayRule.Weekdays(Set.of(DayOfWeek.MONDAY, DayOfWeek.FRIDAY)));

		assertThat(schedule.nextAfter(NEW_YEAR)).contains(Instant.parse("2026-01-02T09:00:00Z"));
		assertThat(schedule.nextAfter(Instant.parse("2026-01-02T09:00:00Z")))
				.contains(Instant.parse("2026-01-05T09:00:00Z"));
	}

	@Test
	void certainDaysOfTheMonthSkipMonthsWithoutThatDay() {
		CollectionSchedule schedule = new CollectionSchedule(List.of(time("06:30")),
				DayRule.of(DayRuleKind.MONTH_DAYS, null, List.of(31), null, null));

		assertThat(schedule.nextAfter(Instant.parse("2026-01-31T07:00:00Z")))
				.contains(Instant.parse("2026-03-31T06:30:00Z"));
	}

	@Test
	void everyNDaysCountsFromItsStartDate() {
		CollectionSchedule schedule = new CollectionSchedule(List.of(time("12:00")),
				new DayRule.EveryNDays(3, LocalDate.parse("2026-01-02")));

		assertThat(schedule.nextAfter(NEW_YEAR)).contains(Instant.parse("2026-01-02T12:00:00Z"));
		assertThat(schedule.nextAfter(Instant.parse("2026-01-02T12:00:00Z")))
				.contains(Instant.parse("2026-01-05T12:00:00Z"));
	}

	@Test
	void theLongestGapIsTheWidestSpacingBetweenRunTimes() {
		assertThat(new CollectionSchedule(List.of(time("01:00"), time("17:00")), new DayRule.EveryDay())
				.longestGapFrom(NEW_YEAR)).isEqualTo(Duration.ofHours(16));
		assertThat(new CollectionSchedule(List.of(time("09:00")), new DayRule.Weekdays(Set.of(DayOfWeek.MONDAY)))
				.longestGapFrom(NEW_YEAR)).isEqualTo(Duration.ofDays(7));
		assertThat(new CollectionSchedule(List.of(time("09:00")),
				DayRule.of(DayRuleKind.MONTH_DAYS, null, List.of(30), null, null))
				.longestGapFrom(NEW_YEAR)).as("January 30 to March 30").isEqualTo(Duration.ofDays(59));
	}

	@Test
	void aScheduleNeedsATimeAndADayRuleWithWhatItsKindUses() {
		assertThatThrownBy(() -> new CollectionSchedule(List.of(), new DayRule.EveryDay()))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> DayRule.of(DayRuleKind.WEEKDAYS, List.of(), null, null, null))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> DayRule.of(DayRuleKind.MONTH_DAYS, null, List.of(0, 15), null, null))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> DayRule.of(DayRuleKind.EVERY_N_DAYS, null, null, 2, null))
				.isInstanceOf(IllegalArgumentException.class);
	}

	private static LocalTime time(String text) {
		return LocalTime.parse(text);
	}
}
