package com.harvester.socialmediaharvester.repository;

import java.time.Instant;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;

import com.harvester.socialmediaharvester.model.DeletedRows;

import reactor.core.publisher.Mono;

/**
 * The purge's deletions, at most {@code batch} rows per call; the caller repeats until a batch comes back short.
 * Each batch is one statement, so a Post goes with its Metric Snapshots and Raw Payloads, or none of them.
 */
@Repository
public class RetentionRepository {

	/** Every Handle of the Platform. */
	private static final String ANY_HANDLE = "TRUE";

	/**
	 * Handle Snapshots of Handles without an Active or Expired Authorization, given the snapshot's alias: they record
	 * no Authorization of their own. An Expired one deletes nothing until it becomes Revoked (ADR 0005).
	 */
	private static final String PLAIN_HANDLE = """
			NOT EXISTS (SELECT 1 FROM handle_authorization a
			            WHERE a.handle_id = %s.handle_id AND a.state IN ('ACTIVE', 'EXPIRED'))""";

	/**
	 * Rows not fetched under an Active or Expired Authorization, given the row alias.
	 * What the System Credential fetched stays plain-Handle data, also once the Handle is Authorized.
	 */
	private static final String NOT_FETCHED_UNDER_AUTHORIZATION = """
			NOT EXISTS (SELECT 1 FROM handle_authorization a
			            WHERE a.id = %s.authorization_id AND a.state IN ('ACTIVE', 'EXPIRED'))""";

	/** Posts whose latest Raw Payload was not fetched under an Active or Expired Authorization. */
	private static final String POST_NOT_FETCHED_UNDER_AUTHORIZATION = """
			NOT EXISTS (SELECT 1 FROM raw_payload l JOIN handle_authorization a ON a.id = l.authorization_id
			            WHERE l.id = p.latest_raw_payload_id AND a.state IN ('ACTIVE', 'EXPIRED'))""";

	/**
	 * Rows fetched under a Revoked Authorization that its Platform's rule deletes: all Private ones, and the others
	 * from before the cutoff. Given the row's alias and its time column.
	 */
	private static final String FETCHED_UNDER_REVOKED = """
			%1$s.authorization_id IN (SELECT a.id FROM handle_authorization a WHERE a.state = 'REVOKED')
			AND (%1$s.label = 'PRIVATE' OR %1$s.%2$s < :cutoff)""";

	/**
	 * Rows read with the token of an Authorization a Data Deletion Request covers, given the row's alias: Private
	 * and Public alike. What the System Credential fetched (no {@code authorization_id}) stays (ADR 0005).
	 */
	private static final String UNDER_DELETION_REQUEST = """
			EXISTS (SELECT 1 FROM data_deletion_request_authorization d
			        WHERE d.data_deletion_request_id = :request AND d.authorization_id = %s.authorization_id)""";

	/** Posts whose latest Raw Payload was read under an Authorization the Data Deletion Request covers. */
	private static final String POST_LATEST_UNDER_DELETION_REQUEST = """
			EXISTS (SELECT 1 FROM raw_payload l WHERE l.id = p.latest_raw_payload_id AND %s)"""
			.formatted(UNDER_DELETION_REQUEST.formatted("l"));

	/** Handle Snapshots derived from a Raw Payload read under an Authorization the Data Deletion Request covers. */
	private static final String HANDLE_SNAPSHOT_UNDER_DELETION_REQUEST = """
			EXISTS (SELECT 1 FROM raw_payload l WHERE l.id = s.raw_payload_id AND %s)"""
			.formatted(UNDER_DELETION_REQUEST.formatted("l"));

	/** The newest Public Raw Payload of Post {@code p} that the Data Deletion Request leaves. */
	private static final String NEWEST_PUBLIC_PAYLOAD_KEPT = """
			SELECT max(r.id) FROM raw_payload r
			WHERE r.platform_key = p.platform_key AND r.platform_post_id = p.platform_post_id AND r.label = 'PUBLIC'
			  AND NOT %s""".formatted(UNDER_DELETION_REQUEST.formatted("r"));

	/**
	 * Points a Post whose latest Raw Payload the Data Deletion Request deletes at its newest Public one that stays,
	 * when it has one, so that the Post and what the System Credential collected for it stay.
	 */
	private static final String REPOINT_POSTS = """
			UPDATE post p SET latest_raw_payload_id = (%1$s)
			WHERE p.platform_key = :platform AND %2$s AND (%1$s) IS NOT NULL
			""".formatted(NEWEST_PUBLIC_PAYLOAD_KEPT, POST_LATEST_UNDER_DELETION_REQUEST);

	private static final String DELETE_POSTS ="""
			WITH doomed AS (
			    SELECT p.id, p.platform_key, p.platform_post_id FROM post p
			    WHERE p.platform_key = :platform AND (%s) AND %s
			    ORDER BY p.id LIMIT :batch
			), deleted_snapshots AS (
			    DELETE FROM metric_snapshot WHERE post_id IN (SELECT id FROM doomed) RETURNING 1
			), deleted_posts AS (
			    DELETE FROM post WHERE id IN (SELECT id FROM doomed) RETURNING 1
			), deleted_payloads AS (
			    DELETE FROM raw_payload r USING doomed d
			    WHERE r.platform_key = d.platform_key AND r.platform_post_id = d.platform_post_id RETURNING 1
			)
			SELECT (SELECT count(*) FROM deleted_payloads) AS raw_payloads,
			       (SELECT count(*) FROM deleted_posts) AS posts,
			       (SELECT count(*) FROM deleted_snapshots) AS metric_snapshots,
			       0::bigint AS handle_snapshots
			""";

	private static final String DELETE_METRIC_SNAPSHOTS = """
			WITH doomed AS (
			    SELECT m.id FROM metric_snapshot m JOIN post p ON p.id = m.post_id
			    WHERE p.platform_key = :platform AND %s AND %s
			    ORDER BY m.id LIMIT :batch
			), deleted AS (
			    DELETE FROM metric_snapshot WHERE id IN (SELECT id FROM doomed) RETURNING 1
			)
			SELECT 0::bigint AS raw_payloads, 0::bigint AS posts, (SELECT count(*) FROM deleted) AS metric_snapshots,
			       0::bigint AS handle_snapshots
			""";

	private static final String DELETE_HANDLE_SNAPSHOTS = """
			WITH doomed AS (
			    SELECT s.id FROM handle_snapshot s JOIN handle h ON h.id = s.handle_id
			    WHERE h.platform_key = :platform AND %s AND %s
			    ORDER BY s.id LIMIT :batch
			), deleted AS (
			    DELETE FROM handle_snapshot WHERE id IN (SELECT id FROM doomed) RETURNING 1
			)
			SELECT 0::bigint AS raw_payloads, 0::bigint AS posts, 0::bigint AS metric_snapshots,
			       (SELECT count(*) FROM deleted) AS handle_snapshots
			""";

	/** Snapshots derived from a deleted Raw Payload stay, without it (ADR 0006). */
	private static final String DELETE_RAW_PAYLOADS = """
			WITH doomed AS (
			    SELECT r.id FROM raw_payload r
			    WHERE r.platform_key = :platform AND %s AND %s
			      AND NOT EXISTS (SELECT 1 FROM post p WHERE p.latest_raw_payload_id = r.id)
			      AND %s
			    ORDER BY r.id LIMIT :batch
			), unlinked_metric_snapshots AS (
			    UPDATE metric_snapshot SET raw_payload_id = NULL WHERE raw_payload_id IN (SELECT id FROM doomed)
			    RETURNING 1
			), unlinked_handle_snapshots AS (
			    UPDATE handle_snapshot SET raw_payload_id = NULL WHERE raw_payload_id IN (SELECT id FROM doomed)
			    RETURNING 1
			), deleted AS (
			    DELETE FROM raw_payload WHERE id IN (SELECT id FROM doomed) RETURNING 1
			)
			SELECT (SELECT count(*) FROM deleted) AS raw_payloads, 0::bigint AS posts, 0::bigint AS metric_snapshots,
			       0::bigint AS handle_snapshots
			""";

	/**
	 * Neither the Handle's latest account payload nor a Post's latest Private payload, which re-derives the Post's
	 * latest Private Metric Snapshot as its latest Public payload does the Post (ADR 0006).
	 */
	private static final String NOT_LATEST_OF_HANDLE_OR_PRIVATE_OF_POST = """
			(r.platform_post_id IS NOT NULL OR r.id <> (SELECT max(l.id) FROM raw_payload l
			                                            WHERE l.handle_id = r.handle_id AND l.platform_post_id IS NULL))
			AND (r.platform_post_id IS NULL OR r.label <> 'PRIVATE'
			     OR r.id <> (SELECT max(l.id) FROM raw_payload l
			                 WHERE l.platform_key = r.platform_key AND l.platform_post_id = r.platform_post_id
			                   AND l.label = 'PRIVATE'))""";

	/** A snapshot observed before the cutoff, given the snapshot's alias. */
	private static final String OBSERVED_BEFORE = "%s.observed_at < :cutoff";

	private static final String DELETE_UNAVAILABLE_POSTS = DELETE_POSTS.formatted("p.unavailable_at IS NOT NULL",
			ANY_HANDLE);

	private static final String DELETE_POSTS_LAST_FETCHED_BEFORE = DELETE_POSTS.formatted("p.last_seen_at < :cutoff",
			plainHandlesOnly(POST_NOT_FETCHED_UNDER_AUTHORIZATION));

	private static final String DELETE_METRIC_SNAPSHOTS_OBSERVED_BEFORE = DELETE_METRIC_SNAPSHOTS.formatted(
			OBSERVED_BEFORE.formatted("m"), plainHandlesOnly(NOT_FETCHED_UNDER_AUTHORIZATION.formatted("m")));

	private static final String DELETE_HANDLE_SNAPSHOTS_OBSERVED_BEFORE = DELETE_HANDLE_SNAPSHOTS.formatted(
			OBSERVED_BEFORE.formatted("s"), plainHandlesOnly(PLAIN_HANDLE.formatted("s")));

	/** The Handle's and Posts' latest Raw Payloads stay only when the bound {@code keepLatest} flag is true. */
	private static final String DELETE_RAW_PAYLOADS_FETCHED_BEFORE = DELETE_RAW_PAYLOADS.formatted(
			"r.fetched_at < :cutoff", plainHandlesOnly(NOT_FETCHED_UNDER_AUTHORIZATION.formatted("r")),
			"(NOT :keepLatest OR " + NOT_LATEST_OF_HANDLE_OR_PRIVATE_OF_POST + ")");

	private static final String DELETE_METRIC_SNAPSHOTS_OF_REVOKED_AUTHORIZATIONS = DELETE_METRIC_SNAPSHOTS
			.formatted(FETCHED_UNDER_REVOKED.formatted("m", "observed_at"), ANY_HANDLE);

	private static final String DELETE_RAW_PAYLOADS_OF_REVOKED_AUTHORIZATIONS = DELETE_RAW_PAYLOADS.formatted(
			FETCHED_UNDER_REVOKED.formatted("r", "fetched_at"), ANY_HANDLE, ANY_HANDLE);

	private static final String DELETE_POSTS_OF_DELETION_REQUEST = DELETE_POSTS.formatted(
			POST_LATEST_UNDER_DELETION_REQUEST, ANY_HANDLE);

	private static final String DELETE_HANDLE_SNAPSHOTS_OF_DELETION_REQUEST = DELETE_HANDLE_SNAPSHOTS.formatted(
			HANDLE_SNAPSHOT_UNDER_DELETION_REQUEST, ANY_HANDLE);

	private static final String DELETE_METRIC_SNAPSHOTS_OF_DELETION_REQUEST = DELETE_METRIC_SNAPSHOTS.formatted(
			UNDER_DELETION_REQUEST.formatted("m"), ANY_HANDLE);

	private static final String DELETE_RAW_PAYLOADS_OF_DELETION_REQUEST = DELETE_RAW_PAYLOADS.formatted(
			UNDER_DELETION_REQUEST.formatted("r"), ANY_HANDLE, ANY_HANDLE);

	private static final String DELETE_EVERY_POST = DELETE_POSTS.formatted(ANY_HANDLE, ANY_HANDLE);

	private static final String DELETE_EVERY_HANDLE_SNAPSHOT = DELETE_HANDLE_SNAPSHOTS.formatted(ANY_HANDLE,
			ANY_HANDLE);

	private static final String DELETE_EVERY_RAW_PAYLOAD = DELETE_RAW_PAYLOADS.formatted(ANY_HANDLE, ANY_HANDLE,
			ANY_HANDLE);

	private final DatabaseClient database;

	public RetentionRepository(DatabaseClient database) {
		this.database = database;
	}

	/** Deletes up to {@code batch} Unavailable Posts of the Platform, with their snapshots and Raw Payloads. */
	public Mono<DeletedRows> deleteUnavailablePosts(String platformKey, int batch) {
		return deleted(database.sql(DELETE_UNAVAILABLE_POSTS)
				.bind("platform", platformKey)
				.bind("batch", batch));
	}

	/**
	 * Deletes up to {@code batch} Posts of the Platform last fetched before the cutoff, with their snapshots and
	 * every Raw Payload of theirs, the latest included.
	 */
	public Mono<DeletedRows> deletePostsLastFetchedBefore(String platformKey, Instant cutoff, boolean plainHandlesOnly,
			int batch) {
		return deleted(database.sql(DELETE_POSTS_LAST_FETCHED_BEFORE)
				.bind("platform", platformKey)
				.bind("cutoff", cutoff)
				.bind("plainHandlesOnly", plainHandlesOnly)
				.bind("batch", batch));
	}

	/** Deletes up to {@code batch} Metric Snapshots of the Platform's Posts observed before the cutoff. */
	public Mono<DeletedRows> deleteMetricSnapshotsObservedBefore(String platformKey, Instant cutoff,
			boolean plainHandlesOnly, int batch) {
		return deleted(database.sql(DELETE_METRIC_SNAPSHOTS_OBSERVED_BEFORE)
				.bind("platform", platformKey)
				.bind("cutoff", cutoff)
				.bind("plainHandlesOnly", plainHandlesOnly)
				.bind("batch", batch));
	}

	/** Deletes up to {@code batch} Handle Snapshots of the Platform's Handles observed before the cutoff. */
	public Mono<DeletedRows> deleteHandleSnapshotsObservedBefore(String platformKey, Instant cutoff,
			boolean plainHandlesOnly, int batch) {
		return deleted(database.sql(DELETE_HANDLE_SNAPSHOTS_OBSERVED_BEFORE)
				.bind("platform", platformKey)
				.bind("cutoff", cutoff)
				.bind("plainHandlesOnly", plainHandlesOnly)
				.bind("batch", batch));
	}

	/**
	 * Deletes up to {@code batch} of the Platform's Raw Payloads fetched before the cutoff. A Post's latest always
	 * stays (it goes with its Post); a Handle's latest and a Post's latest Private one stay when {@code keepLatest}.
	 */
	public Mono<DeletedRows> deleteRawPayloadsFetchedBefore(String platformKey, Instant cutoff,
			boolean plainHandlesOnly, boolean keepLatest, int batch) {
		return deleted(database.sql(DELETE_RAW_PAYLOADS_FETCHED_BEFORE)
				.bind("platform", platformKey)
				.bind("cutoff", cutoff)
				.bind("plainHandlesOnly", plainHandlesOnly)
				.bind("keepLatest", keepLatest)
				.bind("batch", batch));
	}

	/**
	 * Deletes up to {@code batch} Metric Snapshots of the Platform's Posts fetched under a Revoked Authorization:
	 * every Private one, and the Public ones observed before the cutoff.
	 */
	public Mono<DeletedRows> deleteMetricSnapshotsOfRevokedAuthorizations(String platformKey, Instant cutoff,
			int batch) {
		return deleted(database.sql(DELETE_METRIC_SNAPSHOTS_OF_REVOKED_AUTHORIZATIONS)
				.bind("platform", platformKey)
				.bind("cutoff", cutoff)
				.bind("batch", batch));
	}

	/**
	 * Deletes up to {@code batch} of the Platform's Raw Payloads fetched under a Revoked Authorization: every Private
	 * one, and the Public ones fetched before the cutoff, except a Post's latest, which goes with its Post.
	 */
	public Mono<DeletedRows> deleteRawPayloadsOfRevokedAuthorizations(String platformKey, Instant cutoff,
			int batch) {
		return deleted(database.sql(DELETE_RAW_PAYLOADS_OF_REVOKED_AUTHORIZATIONS)
				.bind("platform", platformKey)
				.bind("cutoff", cutoff)
				.bind("batch", batch));
	}

	/**
	 * Before a Data Deletion Request's deletions, repoints Posts whose latest Raw Payload it covers.
	 * Gives the number repointed; Posts left over have nothing but what the request deletes.
	 */
	public Mono<Long> repointPostsOfDeletionRequest(String platformKey, long requestId) {
		return database.sql(REPOINT_POSTS)
				.bind("platform", platformKey)
				.bind("request", requestId)
				.fetch()
				.rowsUpdated();
	}

	/**
	 * Deletes up to {@code batch} Posts, with snapshots and Raw Payloads, whose latest Raw Payload the request covers.
	 * Repoint the Posts first, so that only Posts with nothing else go.
	 */
	public Mono<DeletedRows> deletePostsOfDeletionRequest(String platformKey, long requestId, int batch) {
		return deleted(database.sql(DELETE_POSTS_OF_DELETION_REQUEST)
				.bind("platform", platformKey)
				.bind("request", requestId)
				.bind("batch", batch));
	}

	/**
	 * Deletes up to {@code batch} of the Platform's Handle Snapshots derived from a Raw Payload read under an
	 * Authorization the Data Deletion Request covers. Delete them before those Raw Payloads, which they are found by.
	 */
	public Mono<DeletedRows> deleteHandleSnapshotsOfDeletionRequest(String platformKey, long requestId, int batch) {
		return deleted(database.sql(DELETE_HANDLE_SNAPSHOTS_OF_DELETION_REQUEST)
				.bind("platform", platformKey)
				.bind("request", requestId)
				.bind("batch", batch));
	}

	/**
	 * Deletes up to {@code batch} Metric Snapshots of the Platform's Posts, Private and Public, read under an
	 * Authorization the Data Deletion Request covers.
	 */
	public Mono<DeletedRows> deleteMetricSnapshotsOfDeletionRequest(String platformKey, long requestId, int batch) {
		return deleted(database.sql(DELETE_METRIC_SNAPSHOTS_OF_DELETION_REQUEST)
				.bind("platform", platformKey)
				.bind("request", requestId)
				.bind("batch", batch));
	}

	/**
	 * Deletes up to {@code batch} of the Platform's Raw Payloads, Private and Public, read under an Authorization the
	 * Data Deletion Request covers, except a Post's latest, which goes with its Post.
	 */
	public Mono<DeletedRows> deleteRawPayloadsOfDeletionRequest(String platformKey, long requestId, int batch) {
		return deleted(database.sql(DELETE_RAW_PAYLOADS_OF_DELETION_REQUEST)
				.bind("platform", platformKey)
				.bind("request", requestId)
				.bind("batch", batch));
	}

	/** Deletes up to {@code batch} of the Platform's Posts, however recent, with their snapshots and Raw Payloads. */
	public Mono<DeletedRows> deleteEveryPost(String platformKey, int batch) {
		return deleted(database.sql(DELETE_EVERY_POST)
				.bind("platform", platformKey)
				.bind("batch", batch));
	}

	/** Deletes up to {@code batch} Handle Snapshots of the Platform's Handles, however recent. */
	public Mono<DeletedRows> deleteEveryHandleSnapshot(String platformKey, int batch) {
		return deleted(database.sql(DELETE_EVERY_HANDLE_SNAPSHOT)
				.bind("platform", platformKey)
				.bind("batch", batch));
	}

	/**
	 * Deletes up to {@code batch} of the Platform's Raw Payloads, however recent, Handles' latest included. A Post's
	 * latest stays with its Post, so delete the Posts first.
	 */
	public Mono<DeletedRows> deleteEveryRawPayload(String platformKey, int batch) {
		return deleted(database.sql(DELETE_EVERY_RAW_PAYLOAD)
				.bind("platform", platformKey)
				.bind("batch", batch));
	}

	/**
	 * The condition, applied only when the bound {@code plainHandlesOnly} flag is true; otherwise every Handle.
	 * Runs once, when the class loads.
	 */
	private static String plainHandlesOnly(String condition) {
		return "(NOT :plainHandlesOnly OR " + condition + ")";
	}

	private static Mono<DeletedRows> deleted(DatabaseClient.GenericExecuteSpec statement) {
		return statement
				.map(row -> new DeletedRows(row.get("raw_payloads", Long.class), row.get("posts", Long.class),
						row.get("metric_snapshots", Long.class), row.get("handle_snapshots", Long.class)))
				.one();
	}
}
