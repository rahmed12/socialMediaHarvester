package com.harvester.socialmediaharvester.repository;

import java.time.Instant;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;

import com.harvester.socialmediaharvester.model.CollectionRun;
import com.harvester.socialmediaharvester.model.CollectionRunInList;
import com.harvester.socialmediaharvester.model.CollectionRunKind;
import com.harvester.socialmediaharvester.model.CollectionRunStatus;
import com.harvester.socialmediaharvester.model.CollectionRunSummary;

import io.r2dbc.spi.Readable;
import reactor.core.publisher.Flux;

/**
 * Collection Runs as their lists show them, mapped by hand: Spring Data's projections read class files on first
 * use, which blocks the event loop.
 */
@Repository
public class CollectionRunListRepository {

	private static final String RUNS_WITH_ACCOUNT_COUNTS = """
			SELECT r.id, r.handle_id, r.kind, r.status, r.tracking_window_days, r.cost, r.posts_collected,
			       r.started_at, r.ended_at, r.due_at, r.claimed_by, r.override_days, s.followers, s.post_count
			FROM collection_run r
			LEFT JOIN handle_snapshot s ON s.collection_run_id = r.id AND s.label = 'PUBLIC'
			""";

	private static final String RUNS_WITH_HANDLES = """
			SELECT r.*, h.name AS handle_name, h.brand_id, h.platform_key, b.name AS brand_name
			FROM collection_run r
			JOIN handle h ON h.id = r.handle_id
			JOIN brand b ON b.id = h.brand_id
			""";

	private final DatabaseClient database;

	public CollectionRunListRepository(DatabaseClient database) {
		this.database = database;
	}

	/** The Handle's runs, the latest first, after any waiting in the queue. */
	public Flux<CollectionRunSummary> findAllOfHandle(long handleId) {
		return database.sql(RUNS_WITH_ACCOUNT_COUNTS
				+ " WHERE r.handle_id = :handle ORDER BY r.started_at DESC NULLS FIRST, r.id DESC")
				.bind("handle", handleId)
				.map(CollectionRunListRepository::summary)
				.all();
	}

	/**
	 * Runs waiting in the queue of Handles not removed, in the order they would be claimed: Manual Runs first, then
	 * most overdue first.
	 */
	public Flux<CollectionRunInList> findQueued() {
		return database.sql(RUNS_WITH_HANDLES + """
				WHERE r.status = 'QUEUED' AND h.status <> 'REMOVED'
				ORDER BY r.kind = 'MANUAL' DESC, r.due_at, r.id
				""")
				.map(CollectionRunListRepository::inList)
				.all();
	}

	/** The latest runs that started, running ones included, of Handles not removed. */
	public Flux<CollectionRunInList> findRecent(int limit) {
		return database.sql(RUNS_WITH_HANDLES + """
				WHERE r.status <> 'QUEUED' AND h.status <> 'REMOVED'
				ORDER BY r.started_at DESC, r.id DESC
				LIMIT :limit
				""")
				.bind("limit", limit)
				.map(CollectionRunListRepository::inList)
				.all();
	}

	private static CollectionRunInList inList(Readable row) {
		return new CollectionRunInList(run(row), row.get("handle_name", String.class),
				row.get("brand_id", Long.class), row.get("brand_name", String.class),
				row.get("platform_key", String.class));
	}

	private static CollectionRunSummary summary(Readable row) {
		return new CollectionRunSummary(run(row), row.get("followers", Long.class), row.get("post_count", Long.class));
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
