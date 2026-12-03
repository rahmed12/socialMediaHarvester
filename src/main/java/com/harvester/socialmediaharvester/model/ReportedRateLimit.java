package com.harvester.socialmediaharvester.model;

import java.time.Duration;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * A Platform's Rate Limit that the Platform reports itself after every call (Meta's app-wide hourly usage), rather
 * than one the app counts. Calls pause once the reported share reaches the threshold for the run's kind; a
 * Platform that refuses a call for its Rate Limit pauses for {@code pauseWhenReached}.
 *
 * @param scheduledPausePercent the reported share at which scheduled runs stop calling
 * @param manualPausePercent the reported share at which Manual Runs stop calling, higher than the scheduled one so
 *        some of the budget is held back for them
 * @param pauseWhenReached how long every run on the Platform waits after it refused a call for its Rate Limit
 * @param recheckAfter how old a reported share may get before one call is let through to read it again, since the
 *        share only drops as the Platform's window rolls on
 */
public record ReportedRateLimit(@Min(1) @Max(100) int scheduledPausePercent, @Min(1) @Max(100) int manualPausePercent,
		@NotNull Duration pauseWhenReached, @NotNull Duration recheckAfter) {

	/** The reported share at which runs of this kind stop calling. */
	public int pausePercentFor(CollectionRunKind kind) {
		return kind == CollectionRunKind.MANUAL ? manualPausePercent : scheduledPausePercent;
	}
}
