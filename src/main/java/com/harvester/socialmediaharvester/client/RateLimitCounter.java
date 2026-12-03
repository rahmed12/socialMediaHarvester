package com.harvester.socialmediaharvester.client;

import reactor.core.publisher.Mono;

/**
 * The core's count of a Platform's Rate Limit, passed in to a Harvester. A Harvester charges every call before
 * making it and stops early, with a partial Harvest, once a charge is refused.
 */
@FunctionalInterface
public interface RateLimitCounter {

	/** Charges a call's cost to the Platform's main quota bucket; emits {@code false} when it has no room left. */
	Mono<Boolean> charge(int units);

	/**
	 * Charges a call's cost to one of the Platform's other quota buckets, such as YouTube's Analytics API, named as
	 * in {@code Platform.countedRateLimits()}. A counter that keeps no buckets apart charges it like any other call.
	 */
	default Mono<Boolean> charge(String bucket, int units) {
		return charge(units);
	}
}
