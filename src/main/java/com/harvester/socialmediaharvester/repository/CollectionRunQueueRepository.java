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
	 * it, and never a run of a Handle that has one running or is not active. {@code LIMIT NULL} is no limit.
	 */
	private static final String CLAIM = """
			UPDATE collection_run SET status = 'RUNNING', started_at = :now, claimed_by = :claimer
			WHERE id IN (
			    SELECT r.id FROM collection_run r JOIN handle h ON h.id = r.handle_id
			    WHERE r.status = 'QUEUED' AND r.due_at <= :now AND h.platform_key = :platform AND h.status = 'ACTIVE'
			      AND (r.kind = 'MANUAL' AND :manualMayStart OR r.kind = 'SCHEDULED' AND :scheduledMayStart)
			      AND NOT EXISTS (SELECT 1 FROM collection_run running
			                      WHERE running.handle_id = r.handle_id AND running.status = 'RUNNING')
			    ORDER BY r.kind = 'MANUAL' DESC, r.due_at, r.id
			    LIMIT CASE WHEN CAST(:maxRunning AS INT) IS NULL THEN NULL
			               ELSE GREATEST(CAST(:maxRunning AS INT) - (
			                   SELECT count(*) FROM collection_run running JOIN handle rh ON rh.id = running.handle_id
			                   WHERE running.status = 'RUNNING' AND rh.platform_key = :platform), 0) END
			    FOR UPDATE OF r SKIP LOCKED)
			RETURNING *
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
	 * that one, which is emitted instead.
	 */
	public Mono<CollectionRun> queueManual(long handleId, Integer overrideDays, int platformDefaultDays,
			Instant dueAt) {
		GenericExecuteSpec queue = database.sql("""
				INSERT INTO collection_run (handle_id, kind, status, tracking_window_days, override_days, due_at)
				SELECT h.id, 'MANUAL', 'QUEUED',
				       COALESCE(CAST(:override AS INT), h.tracking_window_days, :defaultDays), :override, :due
				FROM handle h WHERE h.id = :handle
				ON CONFLICT (handle_id) WHERE status = 'QUEUED' AND kind = 'MANUAL'
				DO UPDATE SET due_at = collection_run.due_at
				RETURNING *
				""")
				.bind("handle", handleId)
				.bind("defaultDays", platformDefaultDays)
				.bind("due", dueAt);
		queue = overrideDays == null ? queue.bindNull("override", Integer.class) : queue.bind("override", overrideDays);
		return queue.map(CollectionRunQueueRepository::run).one();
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

	/** Takes queued runs of Handles that are stopped or removed out of the queue. */
	public Mono<Long> dropQueuedOfInactiveHandles() {
		return database.sql("""
				DELETE FROM collection_run r USING handle h
				WHERE h.id = r.handle_id AND r.status = 'QUEUED' AND h.status <> 'ACTIVE'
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
