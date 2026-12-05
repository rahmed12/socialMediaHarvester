package com.harvester.socialmediaharvester.model;

import java.time.Instant;
import java.util.List;

/**
 * The daily purge at a glance, for the Deletion Log & purge screen.
 *
 * @param lastPurge the latest purge that started, running or ended; {@code null} before the first
 * @param nextPurgeAt when the next purge is due; in the past when one is due and the timer hasn't run it yet
 * @param recentRuns the latest due times, newest first, Missed ones included
 * @param pendingPlatformPurges the whole-Platform purges the next purge carries out, oldest request first
 */
public record PurgeOverview(PurgeRun lastPurge, Instant nextPurgeAt, List<PurgeRun> recentRuns,
		List<PlatformPurge> pendingPlatformPurges) {
}
