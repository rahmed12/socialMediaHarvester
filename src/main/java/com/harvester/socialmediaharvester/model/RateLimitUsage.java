package com.harvester.socialmediaharvester.model;

import java.time.Instant;

/** How much of a Platform's counted Rate Limit the current day has used, for the Rate Limits screen. */
public record RateLimitUsage(String platformKey, String platformName, String bucket, int used, int cap, int reserve,
		Instant resetsAt) {

	/** How many units Manual Runs may still use today, the reserve included. */
	public int remainingForManualRuns() {
		return Math.max(cap - used, 0);
	}

	/** How much of the reserve held back for Manual Runs is still unused today. */
	public int remainingReserve() {
		return Math.min(reserve, remainingForManualRuns());
	}
}
