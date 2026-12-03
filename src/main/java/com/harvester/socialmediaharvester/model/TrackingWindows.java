package com.harvester.socialmediaharvester.model;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * When each Platform's Tracking Window starts now: a Post published since then is Tracked. A Platform without a
 * plug-in any more has no window, so its Posts are Frozen.
 */
public record TrackingWindows(Map<String, Instant> startByPlatform) {

	public static TrackingWindows of(Map<String, Integer> daysByPlatform, Instant now) {
		return new TrackingWindows(daysByPlatform.entrySet().stream()
				.collect(Collectors.toUnmodifiableMap(Map.Entry::getKey,
						days -> now.minus(Duration.ofDays(days.getValue())))));
	}
}
