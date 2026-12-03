package com.harvester.socialmediaharvester.dto;

import java.time.Instant;

/** One Platform's row on the Rate Limits screen: units used today, the daily cap, the reserve and the next reset. */
public record RateLimitResponse(String platform, String platformName, int used, int cap, int reserve,
		Instant resetsAt) {
}
