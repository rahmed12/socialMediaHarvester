package com.harvester.socialmediaharvester.model;

import java.time.Duration;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;

/**
 * A Rate Limit the Platform reports after every call (Meta's app-wide hourly usage) rather than one the app counts.
 * Calls pause at the run kind's threshold, or for {@link #pauseWhenReached()} after the Platform refuses one.
 *
 * @param name Platforms naming the same one share it, its reports and pause (Instagram and Facebook: {@code meta})
 * @param scheduledPausePercent the reported share at which scheduled runs stop calling
 * @param manualPausePercent the share at which Manual Runs stop; above the scheduled one, to hold some back for them
 * @param pauseWhenReachedHours how long every run on it waits after a call was refused for the Rate Limit
 * @param recheckAfterMinutes how stale a share may get before one call rereads it; it only drops as the window rolls
 */
public record ReportedRateLimit(@NotBlank String name, @Min(1) @Max(100) int scheduledPausePercent,
		@Min(1) @Max(100) int manualPausePercent, @Positive int pauseWhenReachedHours,
		@Positive int recheckAfterMinutes) {

	/** How long every run on it waits after a call was refused for the Rate Limit. */
	public Duration pauseWhenReached() {
		return Duration.ofHours(pauseWhenReachedHours);
	}

	/** How stale a reported share may get before one call rereads it. */
	public Duration recheckAfter() {
		return Duration.ofMinutes(recheckAfterMinutes);
	}

	/** The reported share at which runs of this kind stop calling. */
	public int pausePercentFor(CollectionRunKind kind) {
		return kind == CollectionRunKind.MANUAL ? manualPausePercent : scheduledPausePercent;
	}
}
