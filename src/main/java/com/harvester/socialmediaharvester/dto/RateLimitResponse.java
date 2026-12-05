package com.harvester.socialmediaharvester.dto;

import java.time.Instant;

/**
 * One quota bucket's row on the Rate Limits screen: units used today, the daily cap, the reserve and the next
 * reset. A Platform can have several buckets, such as YouTube's Data API and Analytics API.
 */
public record RateLimitResponse(String platform, String platformName, String bucket, int used, int cap, int reserve,
		Instant resetsAt) {
}
