package com.harvester.socialmediaharvester.client;

import com.harvester.socialmediaharvester.model.ReportedUsage;

import reactor.core.publisher.Mono;

/**
 * The core's count of a Platform's Rate Limit, passed in to a Harvester. A Harvester charges every call before
 * making it and stops early, with a partial Harvest, once a charge is refused. A Harvester whose Platform reports
 * its own usage passes on every report, and every refusal for the Rate Limit, so later charges can be refused.
 */
@FunctionalInterface
public interface RateLimitCounter {

	/** Charges a call's cost; emits {@code false} when the Rate Limit has no room left for it. */
	Mono<Boolean> charge(int units);

	/** The usage the Platform reported with a call's answer, such as Meta's {@code X-App-Usage}. */
	default Mono<Void> reportUsage(ReportedUsage usage) {
		return Mono.empty();
	}

	/** The Platform refused a call because its Rate Limit was reached, such as Meta's error code 4. */
	default Mono<Void> reportLimitReached() {
		return Mono.empty();
	}
}
