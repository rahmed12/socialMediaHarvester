package com.harvester.socialmediaharvester.model;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * A Handle's own UTC clock times, to the minute, plus one day rule (ADR 0008). Run times are anchored to the clock:
 * the next one comes from the schedule alone, never from when an earlier run started.
 */
public record CollectionSchedule(List<LocalTime> times, DayRule dayRule) {

	/** Far enough ahead to reach any day rule's next run day: the 29th of February, or a start date to come. */
	private static final int DAYS_SEARCHED = 4 * 366 + DayRule.MOST_DAYS_APART;

	public CollectionSchedule {
		if (times == null || times.isEmpty() || times.stream().anyMatch(Objects::isNull)) {
			throw new IllegalArgumentException("A Collection Schedule needs at least one time");
		}
		if (dayRule == null) {
			throw new IllegalArgumentException("A Collection Schedule needs a day rule");
		}
		times = times.stream().map(time -> time.truncatedTo(ChronoUnit.MINUTES)).distinct().sorted().toList();
	}

	/** The first run time strictly after the moment, or empty when the day rule never comes round again. */
	public Optional<Instant> nextAfter(Instant moment) {
		LocalDate firstDay = LocalDate.ofInstant(moment, ZoneOffset.UTC);
		for (int offset = 0; offset <= DAYS_SEARCHED; offset++) {
			Optional<Instant> runTime = firstRunTimeAfter(firstDay.plusDays(offset), moment);
			if (runTime.isPresent()) {
				return runTime;
			}
		}
		return Optional.empty();
	}

	private Optional<Instant> firstRunTimeAfter(LocalDate day, Instant moment) {
		if (!dayRule.includes(day)) {
			return Optional.empty();
		}
		return times.stream()
				.map(time -> day.atTime(time).toInstant(ZoneOffset.UTC))
				.filter(runTime -> runTime.isAfter(moment))
				.findFirst();
	}

	/** The longest time between two run times in the year after the moment. */
	public Duration longestGapFrom(Instant moment) {
		Instant yearLater = moment.plus(Duration.ofDays(366));
		Duration longest = Duration.ZERO;
		Instant previous = nextAfter(moment).orElse(null);
		while (previous != null && previous.isBefore(yearLater)) {
			Instant next = nextAfter(previous).orElse(null);
			if (next != null && Duration.between(previous, next).compareTo(longest) > 0) {
				longest = Duration.between(previous, next);
			}
			previous = next;
		}
		return longest;
	}
}
