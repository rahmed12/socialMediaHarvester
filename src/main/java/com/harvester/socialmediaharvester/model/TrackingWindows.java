package com.harvester.socialmediaharvester.model;

import java.time.Instant;
import java.util.Map;

/**
 * Decides as of {@code now} whether a Post is Tracked: by its Handle's Tracking Window, else its Platform's default.
 * A Platform without a plug-in has no window, so its Posts are Frozen; a Tracking Window Override never applies.
 */
public record TrackingWindows(Map<String, Integer> defaultDaysByPlatform, Instant now) {
}
