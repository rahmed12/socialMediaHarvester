package com.harvester.socialmediaharvester.model;

/** How many rows of each kind a deletion removed; the Deletion Log keeps these, never the rows themselves. */
public record DeletedRows(long rawPayloads, long posts, long metricSnapshots, long handleSnapshots) {

	public static final DeletedRows NONE = new DeletedRows(0, 0, 0, 0);

	public DeletedRows plus(DeletedRows other) {
		return new DeletedRows(rawPayloads + other.rawPayloads, posts + other.posts,
				metricSnapshots + other.metricSnapshots, handleSnapshots + other.handleSnapshots);
	}

	public long total() {
		return rawPayloads + posts + metricSnapshots + handleSnapshots;
	}
}
