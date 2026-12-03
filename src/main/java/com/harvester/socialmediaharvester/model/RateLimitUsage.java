package com.harvester.socialmediaharvester.model;

import java.time.Instant;

/** How much of a Platform's counted Rate Limit the current day has used, for the Rate Limits screen. */
public record RateLimitUsage(String platformKey, String platformName, String bucket, int used, int cap, int reserve,
		Instant resetsAt) {
}
