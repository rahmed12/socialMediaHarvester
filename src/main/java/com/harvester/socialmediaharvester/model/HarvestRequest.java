package com.harvester.socialmediaharvester.model;

import java.time.Instant;
import java.util.List;

/**
 * What a Harvester is asked to collect: the Handle's account, and every Post published from
 * {@code trackingWindowStart} on (the run's Tracking Window counted back from when it started).
 *
 * @param trackedPostIds known Tracked Posts, refreshed even when paging misses them, reported gone if deleted
 * @param handleName the stored name, for a Platform that looks accounts up by name (Instagram's Business Discovery)
 * @param ownerToken the Active Authorization's access token; {@code null} reads with the System Credential only
 */
public record HarvestRequest(String platformAccountId, Instant trackingWindowStart, List<String> trackedPostIds,
		String handleName, Secret ownerToken) {

	public HarvestRequest {
		trackedPostIds = List.copyOf(trackedPostIds);
	}

	/** A plain Handle's request without the Handle's name, for a Platform that reads the account by its id. */
	public HarvestRequest(String platformAccountId, Instant trackingWindowStart, List<String> trackedPostIds) {
		this(platformAccountId, trackingWindowStart, trackedPostIds, null, null);
	}

	/** A request for a plain Handle with no Tracked Post known yet. */
	public HarvestRequest(String platformAccountId, Instant trackingWindowStart) {
		this(platformAccountId, trackingWindowStart, List.of());
	}

	/** Whether the Handle is an Authorized Handle, so its Private Data is read too. */
	public boolean authorized() {
		return ownerToken != null;
	}
}
