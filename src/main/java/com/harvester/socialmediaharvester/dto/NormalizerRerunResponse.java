package com.harvester.socialmediaharvester.dto;

/** What a re-run of the Normalizer re-derived: Raw Payloads read, and the rows re-derived from them. */
public record NormalizerRerunResponse(long rawPayloads, long posts, long metricSnapshots, long handleSnapshots) {
}
