package com.harvester.socialmediaharvester.client;

import reactor.core.publisher.Mono;

/**
 * The core's count of a Platform's Rate Limit, passed in to a Harvester. A Harvester charges every call before
 * making it and stops early, with a partial Harvest, once a charge is refused.
 */
@FunctionalInterface
public interface RateLimitCounter {

	/** Charges a call's cost; emits {@code false} when the Rate Limit has no room left for it. */
	Mono<Boolean> charge(int units);
}
