package com.harvester.socialmediaharvester.model;

import java.time.Instant;

/**
 * What a Harvester is asked to collect: the Handle's account, and every Post published from
 * {@code trackingWindowStart} on (the run's Tracking Window counted back from when it started).
 *
 * @param ownerToken the access token of the Handle's Active Authorization, or {@code null} for a plain Handle, whose
 *        data is read with the Platform's System Credential only
 */
public record HarvestRequest(String platformAccountId, Instant trackingWindowStart, Secret ownerToken) {

	/** A plain Handle's request: Public Data only, read with the System Credential. */
	public HarvestRequest(String platformAccountId, Instant trackingWindowStart) {
		this(platformAccountId, trackingWindowStart, null);
	}

	/** Whether the Handle is an Authorized Handle, so its Private Data is read too. */
	public boolean authorized() {
		return ownerToken != null;
	}
}
