package com.harvester.socialmediaharvester.model;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * A Platform's Rate Limit that the app counts itself in its ledger: a daily cap of units in one quota bucket, a day
 * that starts at midnight in the Platform's own time zone, and a reserve held back for Manual Runs.
 *
 * @param bucket the pool the units come from, named as the Platform's docs name it
 * @param dailyCap how many units one day allows
 * @param reservePercent the share of the cap only Manual Runs may use
 * @param dayZone the time zone whose midnight starts a new day
 */
public record CountedRateLimit(String bucket, int dailyCap, int reservePercent, ZoneId dayZone) {

	/** The units held back for Manual Runs. */
	public int reserve() {
		return dailyCap * reservePercent / 100;
	}

	/** How many units a day's runs of this kind may use in total: scheduled runs stop short of the reserve. */
	public int limitFor(CollectionRunKind kind) {
		return kind == CollectionRunKind.MANUAL ? dailyCap : dailyCap - reserve();
	}

	/** The ledger day the moment falls in. */
	public LocalDate dayOf(Instant moment) {
		return LocalDate.ofInstant(moment, dayZone);
	}

	/** When the day the moment falls in ends and the count starts again. */
	public Instant nextResetAfter(Instant moment) {
		return dayOf(moment).plusDays(1).atStartOfDay(dayZone).toInstant();
	}
}
