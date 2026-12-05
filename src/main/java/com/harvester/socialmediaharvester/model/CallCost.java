package com.harvester.socialmediaharvester.model;

/**
 * What one Platform API call cost against the Platform's Rate Limit, in the Platform's own units.
 *
 * @param bucket the quota bucket charged, or {@code null} for the Platform's main one
 */
public record CallCost(String endpoint, String bucket, int units) {

	/** A call charged to the Platform's main quota bucket. */
	public CallCost(String endpoint, int units) {
		this(endpoint, null, units);
	}

	public boolean chargedToMainBucket() {
		return bucket == null;
	}
}
