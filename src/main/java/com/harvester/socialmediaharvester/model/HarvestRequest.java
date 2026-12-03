package com.harvester.socialmediaharvester.model;

import java.time.Instant;
import java.util.List;

/**
 * What a Harvester is asked to collect: the Handle's account, and every Post published from
 * {@code trackingWindowStart} on (the run's Tracking Window counted back from when it started).
 *
 * @param trackedPostIds the Platform post ids of the Handle's known Tracked Posts, which the Harvester refreshes
 *        even when its paging no longer finds them, and reports as gone when the Platform says they no longer exist
 */
public record HarvestRequest(String platformAccountId, Instant trackingWindowStart, List<String> trackedPostIds) {

	public HarvestRequest {
		trackedPostIds = List.copyOf(trackedPostIds);
	}

	/** A request for a Handle with no Tracked Post known yet. */
	public HarvestRequest(String platformAccountId, Instant trackingWindowStart) {
		this(platformAccountId, trackingWindowStart, List.of());
	}
}
