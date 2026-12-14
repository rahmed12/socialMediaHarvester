package com.harvester.socialmediaharvester.model;

/**
 * What one Platform API call cost against the Platform's Rate Limit, in the Platform's own units.
 *
 * @param api the API whose Rate Limit was charged, or {@code null} for the Platform's main one
 */
public record CallCost(String endpoint, String api, int units) {

	/** A call charged to the Platform's main API. */
	public CallCost(String endpoint, int units) {
		this(endpoint, null, units);
	}

	public boolean chargedToMainApi() {
		return api == null;
	}
}
