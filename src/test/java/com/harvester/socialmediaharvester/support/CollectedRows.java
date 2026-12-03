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
	 * Each Raw Payload of the run as {@code "<label> <endpoint> post=<id> authorization=<id>"}: the Authorization
	 * it was fetched with, {@code null} when the System Credential fetched it.
	 */
	public List<String> authorizationsOfRawPayloads(long collectionRunId) {
		// Read on the JUnit thread, after the run has ended.
		return database.sql("""
				SELECT label, endpoint, platform_post_id, authorization_id
				FROM raw_payload WHERE collection_run_id = :run
				""")
				.bind("run", collectionRunId)
				.map(row -> "%s %s post=%s authorization=%s".formatted(row.get("label", String.class),
						row.get("endpoint", String.class), row.get("platform_post_id", String.class),
						row.get("authorization_id", Long.class)))
				.all()
				.collectList()
				.block();
	}

	/**
	 * Every Metric Snapshot of the Post with its label, by Collection Run, as {@code "run=<id> <label> views=<n>
	 * likes=<n> comments=<n> shares=<n> watchTimeSeconds=<n> averageViewDurationSeconds=<n> authorization=<id>"}.
	 */
	public List<String> labelledMetricSnapshotsOfPost(String platformPostId) {
		// Read on the JUnit thread, after the request has ended.
		return database.sql("""
				SELECT m.collection_run_id, m.label, m.views, m.likes, m.comments, m.shares,
				       m.watch_time_seconds::text AS watch_time, m.average_view_duration_seconds::text AS duration,
				       m.authorization_id
				FROM metric_snapshot m JOIN post p ON p.id = m.post_id
				WHERE p.platform_post_id = :post
				ORDER BY m.collection_run_id, m.label
				""")
				.bind("post", platformPostId)
				.map(row -> ("run=%s %s views=%s likes=%s comments=%s shares=%s watchTimeSeconds=%s "
						+ "averageViewDurationSeconds=%s authorization=%s").formatted(
								row.get("collection_run_id", Long.class), row.get("label", String.class),
								row.get("views", Long.class), row.get("likes", Long.class),
								row.get("comments", Long.class), row.get("shares", Long.class),
								row.get("watch_time", String.class), row.get("duration", String.class),
								row.get("authorization_id", Long.class)))
				.all()
				.collectList()
				.block();
	}

	/**
	 * Every Metric Snapshot of the Post with its label and reach, by Collection Run, as {@code "run=<id> <label>
	 * views=<n> reach=<n> likes=<n> authorization=<id>"}.
	 */
	public List<String> reachSnapshotsOfPost(String platformPostId) {
		// Read on the JUnit thread, after the request has ended.
		return database.sql("""
				SELECT m.collection_run_id, m.label, m.views, m.reach, m.likes, m.authorization_id
				FROM metric_snapshot m JOIN post p ON p.id = m.post_id
				WHERE p.platform_post_id = :post
				ORDER BY m.collection_run_id, m.label
				""")
				.bind("post", platformPostId)
				.map(row -> "run=%s %s views=%s reach=%s likes=%s authorization=%s".formatted(
						row.get("collection_run_id", Long.class), row.get("label", String.class),
						row.get("views", Long.class), row.get("reach", Long.class), row.get("likes", Long.class),
						row.get("authorization_id", Long.class)))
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
