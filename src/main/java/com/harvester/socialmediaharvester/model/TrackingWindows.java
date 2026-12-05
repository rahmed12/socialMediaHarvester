package com.harvester.socialmediaharvester.model;

import java.time.Instant;
import java.util.Map;

/**
 * What decides, as of {@code now}, whether a Post is Tracked: its Handle's own Tracking Window, or else its
 * Platform's default one. A Platform without a plug-in any more has no window, so its Posts are Frozen. A Tracking
 * Window Override never changes this: it widens one Manual Run, not the Handle's window.
 */
public record TrackingWindows(Map<String, Integer> defaultDaysByPlatform, Instant now) {
}
