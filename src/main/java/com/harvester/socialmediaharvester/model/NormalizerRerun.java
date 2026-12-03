package com.harvester.socialmediaharvester.model;

/**
 * What a re-run of the Normalizer re-derived (ADR 0003): how many Raw Payloads it read, and how many Posts, Metric
 * Snapshots and Handle Snapshots it re-derived from them in place.
 */
public record NormalizerRerun(long rawPayloads, long posts, long metricSnapshots, long handleSnapshots) {

	public static final NormalizerRerun NOTHING = new NormalizerRerun(0, 0, 0, 0);

	public NormalizerRerun plus(NormalizerRerun other) {
		return new NormalizerRerun(rawPayloads + other.rawPayloads, posts + other.posts,
				metricSnapshots + other.metricSnapshots, handleSnapshots + other.handleSnapshots);
	}
}
