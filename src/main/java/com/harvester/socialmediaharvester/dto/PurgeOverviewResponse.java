package com.harvester.socialmediaharvester.dto;

import java.time.Instant;
import java.util.List;

/**
 * The last and next daily purge, the latest due times, newest first, and the whole-Platform purges waiting for the
 * next purge. {@code lastPurge} is null before any.
 */
public record PurgeOverviewResponse(PurgeRunResponse lastPurge, Instant nextPurgeAt,
		List<PurgeRunResponse> recentRuns, List<PlatformPurgeResponse> pendingPlatformPurges) {
}
