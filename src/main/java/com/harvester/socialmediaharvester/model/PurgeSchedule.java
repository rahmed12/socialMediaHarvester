package com.harvester.socialmediaharvester.model;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

/** The daily purge's due times: once a day at one UTC hour. */
public record PurgeSchedule(int hourUtc) {

	private static final Duration DAY = Duration.ofDays(1);

	/** The latest due time at or before the moment. */
	public Instant latestDueAt(Instant moment) {
		Instant today = LocalDate.ofInstant(moment, ZoneOffset.UTC).atTime(hourUtc, 0).toInstant(ZoneOffset.UTC);
		return today.isAfter(moment) ? today.minus(DAY) : today;
	}

	/** The due time a day after the given one. */
	public Instant dueAfter(Instant dueAt) {
		return dueAt.plus(DAY);
	}
}
