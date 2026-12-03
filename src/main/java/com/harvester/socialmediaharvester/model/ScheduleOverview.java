package com.harvester.socialmediaharvester.model;

import java.time.Duration;
import java.time.Instant;

/**
 * What a Handle's Schedule tab shows.
 *
 * @param trackingWindowDays how many days back each of the Handle's runs looks
 * @param nextRunAt when the next regular run falls due; {@code null} when the Handle gets no scheduled runs, as a
 *        Stopped Handle
 * @param longestGap the longest time between two run times; Posts are missed when it is longer than the Tracking
 *        Window
 */
public record ScheduleOverview(CollectionSchedule schedule, int trackingWindowDays, Instant nextRunAt,
		Duration longestGap) {

	/** Posts published early in the longest gap are past the Tracking Window by the run after it. */
	public boolean gapLongerThanTrackingWindow() {
		return longestGap.compareTo(Duration.ofDays(trackingWindowDays)) > 0;
	}
}
