package com.harvester.socialmediaharvester.model;

import java.time.Duration;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * A Rate Limit the Platform reports after every call (Meta's app-wide hourly usage) rather than one the app counts.
 * Calls pause at the run kind's threshold, or for {@code pauseWhenReached} after the Platform refuses one.
 *
 * @param name Platforms naming the same one share it, its reports and pause (Instagram and Facebook: {@code meta})
 * @param scheduledPausePercent the reported share at which scheduled runs stop calling
 * @param manualPausePercent the share at which Manual Runs stop; above the scheduled one, to hold some back for them
 * @param pauseWhenReached how long every run on it waits after a call was refused for the Rate Limit
 * @param recheckAfter how stale a share may get before one call rereads it, as it only drops as the window rolls on
 */
public record ReportedRateLimit(@NotBlank String name, @Min(1) @Max(100) int scheduledPausePercent,
		@Min(1) @Max(100) int manualPausePercent, @NotNull Duration pauseWhenReached, @NotNull Duration recheckAfter) {

	/** The reported share at which runs of this kind stop calling. */
	public int pausePercentFor(CollectionRunKind kind) {
		return kind == CollectionRunKind.MANUAL ? manualPausePercent : scheduledPausePercent;
	}
}
