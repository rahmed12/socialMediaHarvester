package com.harvester.socialmediaharvester.model;

/**
 * A Collection Run as the Handle's Runs tab lists it, with the account counts it recorded; {@code null} when it
 * recorded none.
 */
public record CollectionRunSummary(CollectionRun run, Long followers, Long postCount) {
}
