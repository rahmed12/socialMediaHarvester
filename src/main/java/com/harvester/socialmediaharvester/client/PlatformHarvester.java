package com.harvester.socialmediaharvester.client;

import com.harvester.socialmediaharvester.model.Harvest;
import com.harvester.socialmediaharvester.model.HarvestRequest;

import reactor.core.publisher.Mono;

/**
 * Collects one Handle from one Platform (ADR 0004). It pages and batches however its API needs, charges every call
 * to {@code rateLimit}, and never saves anything: the core stores what the {@link Harvest} holds.
 */
@FunctionalInterface
public interface PlatformHarvester {

	Mono<Harvest> harvest(HarvestRequest request, RateLimitCounter rateLimit);
}
