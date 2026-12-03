package com.harvester.socialmediaharvester.model;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.EnumSet;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;

/** On which UTC days a Collection Schedule's times apply. */
public sealed interface DayRule {

	/** The longest every-N-days rule: once a year. */
	int MOST_DAYS_APART = 366;

	DayRuleKind kind();

	boolean includes(LocalDate day);

	/**
	 * The day rule of this kind, from the fields that kind uses; the others are ignored. Fails with
	 * {@link IllegalArgumentException} when a field the kind needs is missing or out of range.
	 */
	static DayRule of(DayRuleKind kind, Collection<DayOfWeek> weekdays, Collection<Integer> monthDays,
			Integer everyDays, LocalDate startDate) {
		if (kind == null) {
			throw new IllegalArgumentException("Pick a day rule");
		}
		return switch (kind) {
			case EVERY_DAY -> new EveryDay();
			case WEEKDAYS -> new Weekdays(weekdays == null ? Set.of() : Set.copyOf(weekdays));
			case MONTH_DAYS -> new MonthDays(monthDays == null ? new TreeSet<>() : new TreeSet<>(monthDays));
			case EVERY_N_DAYS -> new EveryNDays(everyDays == null ? 0 : everyDays, startDate);
		};
	}

	record EveryDay() implements DayRule {

		@Override
		public DayRuleKind kind() {
			return DayRuleKind.EVERY_DAY;
		}

		@Override
		public boolean includes(LocalDate day) {
			return true;
		}
	}

	record Weekdays(Set<DayOfWeek> days) implements DayRule {

		public Weekdays {
			if (days.isEmpty()) {
				throw new IllegalArgumentException("Pick at least one weekday");
			}
			days = Set.copyOf(EnumSet.copyOf(days));
		}

		@Override
		public DayRuleKind kind() {
			return DayRuleKind.WEEKDAYS;
		}

		@Override
		public boolean includes(LocalDate day) {
			return days.contains(day.getDayOfWeek());
		}
	}

	/** Days of the month; a month without one of them (the 31st in April) has no run on it. */
	record MonthDays(SortedSet<Integer> days) implements DayRule {

		public MonthDays {
			if (days.isEmpty() || days.first() < 1 || days.last() > 31) {
				throw new IllegalArgumentException("Pick days of the month from 1 to 31");
			}
			days = new TreeSet<>(days);
		}

		@Override
		public DayRuleKind kind() {
			return DayRuleKind.MONTH_DAYS;
		}

		@Override
		public boolean includes(LocalDate day) {
			return days.contains(day.getDayOfMonth());
		}
	}

	/** Every {@code days} days, counted from {@code startDate}, which is itself a run day. */
	record EveryNDays(int days, LocalDate startDate) implements DayRule {

		public EveryNDays {
			if (days < 1 || days > MOST_DAYS_APART) {
				throw new IllegalArgumentException("Every N days needs N from 1 to " + MOST_DAYS_APART);
			}
			if (startDate == null) {
				throw new IllegalArgumentException("Every N days needs a start date");
			}
		}

		@Override
		public DayRuleKind kind() {
			return DayRuleKind.EVERY_N_DAYS;
		}

		@Override
		public boolean includes(LocalDate day) {
			return !day.isBefore(startDate) && ChronoUnit.DAYS.between(startDate, day) % days == 0;
		}
	}
}
