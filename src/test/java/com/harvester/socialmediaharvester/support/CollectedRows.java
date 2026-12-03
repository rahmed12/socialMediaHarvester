package com.harvester.socialmediaharvester.support;

import java.time.Instant;
import java.util.List;

import org.springframework.r2dbc.core.DatabaseClient;

/**
 * Reads what a Collection Run stored that no API serves to the tests yet: its Raw Payloads, whose content only
 * Admins will see, in the Post side panel (#33), and every Metric Snapshot of a Post.
 */
public final class CollectedRows {

	private final DatabaseClient database;

	CollectedRows(DatabaseClient database) {
		this.database = database;
	}

	/**
	 * Each Raw Payload of the run as {@code "<platform> <label> <endpoint> <api version> <fetched at> post=<id>"},
	 * followed by the id inside its stored content, as {@code channel=<id>} for the Handle's or {@code video=<id>}.
	 */
	public List<String> rawPayloadsOfRun(long collectionRunId) {
		// Read on the JUnit thread, after the run has ended.
		return database.sql("""
				SELECT platform_key, label, endpoint, api_version, fetched_at, platform_post_id,
				       content ->> 'id' AS content_id
				FROM raw_payload WHERE collection_run_id = :run
				""")
				.bind("run", collectionRunId)
				.map(row -> {
					String postId = row.get("platform_post_id", String.class);
					return "%s %s %s %s %s post=%s %s=%s".formatted(row.get("platform_key", String.class),
							row.get("label", String.class), row.get("endpoint", String.class),
							row.get("api_version", String.class), row.get("fetched_at", Instant.class), postId,
							postId == null ? "channel" : "video", row.get("content_id", String.class));
				})
				.all()
				.collectList()
				.block();
	}

	/**
	 * Every Metric Snapshot of the Post, by Collection Run, as {@code "run=<id> views=<n> likes=<n>"}; the Posts tab
	 * shows only the latest.
	 */
	public List<String> metricSnapshotsOfPost(String platformPostId) {
		// Read on the JUnit thread, after the request has ended.
		return database.sql("""
				SELECT m.collection_run_id, m.views, m.likes
				FROM metric_snapshot m JOIN post p ON p.id = m.post_id
				WHERE p.platform_post_id = :post
				ORDER BY m.collection_run_id
				""")
				.bind("post", platformPostId)
				.map(row -> "run=%s views=%s likes=%s".formatted(row.get("collection_run_id", Long.class),
						row.get("views", Long.class), row.get("likes", Long.class)))
				.all()
				.collectList()
				.block();
	}
}
