package com.harvester.socialmediaharvester.client;

import com.harvester.socialmediaharvester.model.ReportedUsage;

import reactor.core.publisher.Mono;

/**
 * The core's count of a Platform's Rate Limit: a Harvester charges every call first and stops with a partial Harvest
 * once refused. It passes on every usage report and Rate Limit refusal, so later charges can be refused.
 */
@FunctionalInterface
public interface RateLimitCounter {

	/** Charges a call's cost to the Platform's main quota bucket; emits {@code false} when it has no room left. */
	Mono<Boolean> charge(int units);

	/** The usage the Platform reported with a call's answer, such as Meta's {@code X-App-Usage}. */
	default Mono<Void> reportUsage(ReportedUsage usage) {
		return Mono.empty();
	}

	/** The Platform refused a call because its Rate Limit was reached, such as Meta's error code 4. */
	default Mono<Void> reportLimitReached() {
		return Mono.empty();
	}

	/**
	 * Charges a call's cost to one of the Platform's other quota buckets, such as YouTube's Analytics API, named as
	 * in {@code Platform.countedRateLimits()}. A counter that keeps no buckets apart charges it like any other call.
	 */
	default Mono<Boolean> charge(String bucket, int units) {
		return charge(units);
	}
}
