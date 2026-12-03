package com.harvester.socialmediaharvester.model;

import java.time.Instant;

/**
 * What a Harvester is asked to collect: the Handle's account, and every Post published from
 * {@code trackingWindowStart} on (the run's Tracking Window counted back from when it started).
 */
public record HarvestRequest(String platformAccountId, Instant trackingWindowStart) {
}
