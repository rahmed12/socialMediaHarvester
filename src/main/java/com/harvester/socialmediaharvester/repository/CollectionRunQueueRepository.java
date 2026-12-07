package com.harvester.socialmediaharvester.repository;

import java.time.Instant;
import java.util.OptionalInt;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.r2dbc.core.DatabaseClient.GenericExecuteSpec;
import org.springframework.stereotype.Repository;

import com.harvester.socialmediaharvester.model.CollectionRun;
import com.harvester.socialmediaharvester.model.CollectionRunKind;
import com.harvester.socialmediaharvester.model.CollectionRunStatus;

import io.r2dbc.spi.Readable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * The run queue in the database, shared by every app instance on it: queued runs wait there until one instance
 * claims them.
 */
@Repository
public class CollectionRunQueueRepository {

	/**
	 * Holds the Platform's claim lock until the transaction ends, so two instances never count the same running runs
	 * and together go past {@code max-parallel-runs}.
	 */
	private static final String LOCK_PLATFORM_CLAIMS = "SELECT pg_advisory_xact_lock(hashtext(:lock))";

	/**
	 * Manual Runs ahead of scheduled ones, then most overdue first; each kind only while the Rate Limit has room for
	 * it, and never a run of a Handle that has one running or is not active, but for a Stopped Handle's Retention
	 * Refresh: it keeps Private Data, which must still be refreshed (ADR 0009). A Retention Refresh has the room of a
	 * scheduled run, and starts only once no Collection Run is waiting on the Platform. A Handle can have a run of
	 * each kind waiting, so only its first one in that order is claimed: a Handle has at most one running run.
	 * {@code LIMIT NULL} is no limit. The runs are selected once, in materialized CTEs: inside
	 * {@code WHERE id IN (…)} PostgreSQL may run the selection again for each row, and {@code SKIP LOCKED} then
	 * passes over the runs already claimed to the next.
	 */
	private static final String CLAIM = """
			WITH waiting AS MATERIALIZED (
			    SELECT r.id, r.handle_id, r.kind, r.due_at FROM collection_run r JOIN handle h ON h.id = r.handle_id
			    WHERE r.status = 'QUEUED' AND r.due_at <= :now AND h.platform_key = :platform
			      AND (h.status = 'ACTIVE' OR h.status = 'STOPPED' AND r.kind = 'RETENTION_REFRESH')
			      AND (r.kind = 'MANUAL' AND :manualMayStart OR r.kind = 'SCHEDULED' AND :scheduledMayStart
			           OR r.kind = 'RETENTION_REFRESH' AND :scheduledMayStart
			              AND NOT EXISTS (SELECT 1 FROM collection_run waiting
			                              JOIN handle wh ON wh.id = waiting.handle_id
			                              WHERE waiting.status = 'QUEUED' AND waiting.due_at <= :now
			                                AND waiting.kind <> 'RETENTION_REFRESH' AND wh.platform_key = :platform
			                                AND wh.status = 'ACTIVE'))
			      AND NOT EXISTS (SELECT 1 FROM collection_run running
			                      WHERE running.handle_id = r.handle_id AND running.status = 'RUNNING')
			    FOR UPDATE OF r SKIP LOCKED),
			first_of_handle AS MATERIALIZED (
			    SELECT DISTINCT ON (handle_id) id, kind, due_at FROM waiting
			    ORDER BY handle_id, kind = 'MANUAL' DESC, kind = 'RETENTION_REFRESH', due_at, id),
			claimable AS MATERIALIZED (
			    SELECT id FROM first_of_handle
			    ORDER BY kind = 'MANUAL' DESC, kind = 'RETENTION_REFRESH', due_at, id
			    LIMIT CASE WHEN CAST(:maxRunning AS INT) IS NULL THEN NULL
			               ELSE GREATEST(CAST(:maxRunning AS INT) - (
			                   SELECT count(*) FROM collection_run running JOIN handle rh ON rh.id = running.handle_id
			                   WHERE running.status = 'RUNNING' AND rh.platform_key = :platform), 0) END)
			UPDATE collection_run c SET status = 'RUNNING', started_at = :now, claimed_by = :claimer
			FROM claimable WHERE c.id = claimable.id
			RETURNING c.*
			""";

	private final DatabaseClient database;

	public CollectionRunQueueRepository(DatabaseClient database) {
		this.database = database;
	}

	/**
	 * Queues a regular run over the Handle's own Tracking Window, or {@code platformDefaultDays} when it has none,
	 * unless the Handle already has one waiting, which keeps its place; emits whether it was queued.
	 */
	public Mono<Boolean> queueScheduled(long handleId, int platformDefaultDays, Instant dueAt) {
		return database.sql("""
				INSERT INTO collection_run (handle_id, kind, status, tracking_window_days, due_at)
				SELECT h.id, 'SCHEDULED', 'QUEUED', COALESCE(h.tracking_window_days, :defaultDays), :due
				FROM handle h WHERE h.id = :handle
				ON CONFLICT (handle_id) WHERE status = 'QUEUED' AND kind = 'SCHEDULED' DO NOTHING
				""")
				.bind("handle", handleId)
				.bind("defaultDays", platformDefaultDays)
				.bind("due", dueAt)
				.fetch().rowsUpdated()
				.map(rows -> rows > 0);
	}

	/**
	 * Queues a Manual Run over {@code overrideDays}, or when that is {@code null} over the Handle's own Tracking
	 * Window or else {@code platformDefaultDays}, and emits it. A Handle that already has a Manual Run waiting keeps
	 * that one and its place in the queue, which is emitted instead; an {@code overrideDays} given replaces that
	 * run's window, and none keeps it.
	 */
	public Mono<CollectionRun> queueManual(long handleId, Integer overrideDays, int platformDefaultDays,
			Instant dueAt) {
		GenericExecuteSpec queue = database.sql("""
				INSERT INTO collection_run (handle_id, kind, status, tracking_window_days, override_days, due_at)
				SELECT h.id, 'MANUAL', 'QUEUED',
				       COALESCE(CAST(:override AS INT), h.tracking_window_days, :defaultDays), :override, :due
				FROM handle h WHERE h.id = :handle
				ON CONFLICT (handle_id) WHERE status = 'QUEUED' AND kind = 'MANUAL'
				DO UPDATE SET tracking_window_days = CASE WHEN EXCLUDED.override_days IS NULL
				                                          THEN collection_run.tracking_window_days
				                                          ELSE EXCLUDED.tracking_window_days END,
				              override_days = COALESCE(EXCLUDED.override_days, collection_run.override_days)
				RETURNING *
				""")
				.bind("handle", handleId)
				.bind("defaultDays", platformDefaultDays)
				.bind("due", dueAt);
		queue = overrideDays == null ? queue.bindNull("override", Integer.class) : queue.bind("override", overrideDays);
		return queue.map(CollectionRunQueueRepository::run).one();
	}

	/**
	 * Queues a Retention Refresh, due now, for each active or Stopped Handle of the Platform with an Active
	 * Authorization and a Frozen Post last fetched before {@code lastFetchedBefore}. Frozen means published before the
	 * Handle's own Tracking Window, or {@code platformDefaultDays}, counted back from now. A Handle whose last
	 * Retention Refresh started less than a day ago gets none, so a Post that stays due (one the Platform leaves out
	 * without saying it is gone) costs at most one refresh a day. Emits how many were queued.
	 */
	public Mono<Long> queueRetentionRefreshes(String platformKey, int platformDefaultDays, Instant lastFetchedBefore,
			Instant now) {
		return database.sql("""
				INSERT INTO collection_run (handle_id, kind, status, tracking_window_days, due_at)
				SELECT h.id, 'RETENTION_REFRESH', 'QUEUED', COALESCE(h.tracking_window_days, :defaultDays), :now
				FROM handle h
				WHERE h.platform_key = :platform AND h.status IN ('ACTIVE', 'STOPPED')
				  AND EXISTS (SELECT 1 FROM handle_authorization a WHERE a.handle_id = h.id AND a.state = 'ACTIVE')
				  AND EXISTS (SELECT 1 FROM post p
				              WHERE p.handle_id = h.id AND p.unavailable_at IS NULL
				                AND p.last_seen_at < :lastFetchedBefore
				                AND p.published_at < CAST(:now AS TIMESTAMPTZ)
				                    - make_interval(days => COALESCE(h.tracking_window_days, :defaultDays)))
				  AND NOT EXISTS (SELECT 1 FROM collection_run r
				                  WHERE r.handle_id = h.id AND r.kind = 'RETENTION_REFRESH'
				                    AND (r.status IN ('QUEUED', 'RUNNING')
				                         OR r.started_at > CAST(:now AS TIMESTAMPTZ) - INTERVAL '1 day'))
				ON CONFLICT (handle_id) WHERE status = 'QUEUED' AND kind = 'RETENTION_REFRESH' DO NOTHING
				""")
				.bind("platform", platformKey)
				.bind("defaultDays", platformDefaultDays)
				.bind("lastFetchedBefore", lastFetchedBefore)
				.bind("now", now)
				.fetch().rowsUpdated();
	}

	/**
	 * Claims, for {@code claimer}, the Platform's due queued runs that may start now: as many as
	 * {@code maxRunning} allows beside those already running, Manual Runs only if {@code manualMayStart} and
	 * scheduled ones only if {@code scheduledMayStart}. Run inside a transaction: the claim lock and the row locks
	 * last until it ends.
	 */
	public Flux<CollectionRun> claim(String platformKey, OptionalInt maxRunning, boolean manualMayStart,
			boolean scheduledMayStart, Instant now, String claimer) {
		GenericExecuteSpec claim = database.sql(CLAIM)
				.bind("now", now)
				.bind("claimer", claimer)
				.bind("platform", platformKey)
				.bind("manualMayStart", manualMayStart)
				.bind("scheduledMayStart", scheduledMayStart);
		claim = maxRunning.isPresent() ? claim.bind("maxRunning", maxRunning.getAsInt())
				: claim.bindNull("maxRunning", Integer.class);
		return database.sql(LOCK_PLATFORM_CLAIMS)
				.bind("lock", "collection-run-claim:" + platformKey)
				.map(row -> true)
				.all()
				.thenMany(claim.map(CollectionRunQueueRepository::run).all());
	}

	/**
	 * Takes queued runs of Handles that are stopped or removed out of the queue, but for a Stopped Handle's
	 * Retention Refresh.
	 */
	public Mono<Long> dropQueuedOfInactiveHandles() {
		return database.sql("""
				DELETE FROM collection_run r USING handle h
				WHERE h.id = r.handle_id AND r.status = 'QUEUED' AND h.status <> 'ACTIVE'
				  AND NOT (h.status = 'STOPPED' AND r.kind = 'RETENTION_REFRESH')
				""")
				.fetch().rowsUpdated();
	}

	/**
	 * Ends Failed the runs still running since before {@code startedBefore}: their app instance stopped mid-run,
	 * and the Handle would otherwise never run again.
	 */
	public Mono<Long> failRunningSince(Instant startedBefore, Instant now) {
		return database.sql("""
				UPDATE collection_run SET status = 'FAILED', ended_at = :now
				WHERE status = 'RUNNING' AND started_at < :before
				""")
				.bind("now", now)
				.bind("before", startedBefore)
				.fetch().rowsUpdated();
	}

	private static CollectionRun run(Readable row) {
		return new CollectionRun(row.get("id", Long.class), row.get("handle_id", Long.class),
				CollectionRunKind.valueOf(row.get("kind", String.class)),
				CollectionRunStatus.valueOf(row.get("status", String.class)),
				row.get("tracking_window_days", Integer.class), row.get("cost", Integer.class),
				row.get("posts_collected", Integer.class), row.get("started_at", Instant.class),
				row.get("ended_at", Instant.class), row.get("due_at", Instant.class),
				row.get("claimed_by", String.class), row.get("override_days", Integer.class));
	}
}
