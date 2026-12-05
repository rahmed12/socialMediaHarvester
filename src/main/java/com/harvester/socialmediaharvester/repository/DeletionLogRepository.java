package com.harvester.socialmediaharvester.repository;

import java.time.Instant;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;

import com.harvester.socialmediaharvester.model.DeletedRows;
import com.harvester.socialmediaharvester.model.DeletionLogEntry;
import com.harvester.socialmediaharvester.model.DeletionReason;
import com.harvester.socialmediaharvester.model.DeletionScope;

import io.r2dbc.spi.Readable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** The Deletion Log: scope, reason, times and row counts of each deletion, never the deleted content. */
@Repository
public class DeletionLogRepository {

	private final DatabaseClient database;

	public DeletionLogRepository(DatabaseClient database) {
		this.database = database;
	}

	public Mono<Void> save(DeletionLogEntry entry) {
		DatabaseClient.GenericExecuteSpec statement = database.sql("""
				INSERT INTO deletion_log (purge_run_id, platform_key, scope, reason, requested_at, completed_at,
				                          raw_payloads, posts, metric_snapshots, handle_snapshots, confirmation_code)
				VALUES (:purgeRun, :platform, :scope, :reason, :requestedAt, :completedAt, :rawPayloads, :posts,
				        :metricSnapshots, :handleSnapshots, :confirmationCode)
				""")
				.bind("platform", entry.platformKey())
				.bind("scope", entry.scope().name())
				.bind("reason", entry.reason().name())
				.bind("requestedAt", entry.requestedAt())
				.bind("completedAt", entry.completedAt())
				.bind("rawPayloads", entry.deleted().rawPayloads())
				.bind("posts", entry.deleted().posts())
				.bind("metricSnapshots", entry.deleted().metricSnapshots())
				.bind("handleSnapshots", entry.deleted().handleSnapshots());
		statement = entry.purgeRunId() == null ? statement.bindNull("purgeRun", Long.class)
				: statement.bind("purgeRun", entry.purgeRunId());
		statement = entry.confirmationCode() == null ? statement.bindNull("confirmationCode", String.class)
				: statement.bind("confirmationCode", entry.confirmationCode());
		return statement.then();
	}

	/** The latest entries, newest first. */
	public Flux<DeletionLogEntry> findLatest(int count) {
		return database.sql("""
				SELECT id, purge_run_id, platform_key, scope, reason, requested_at, completed_at, raw_payloads, posts,
				       metric_snapshots, handle_snapshots, confirmation_code
				FROM deletion_log ORDER BY completed_at DESC, id DESC LIMIT :count
				""")
				.bind("count", count)
				.map(DeletionLogRepository::entry)
				.all();
	}

	private static DeletionLogEntry entry(Readable row) {
		return new DeletionLogEntry(row.get("id", Long.class), row.get("purge_run_id", Long.class),
				row.get("platform_key", String.class), DeletionScope.valueOf(row.get("scope", String.class)),
				DeletionReason.valueOf(row.get("reason", String.class)), row.get("requested_at", Instant.class),
				row.get("completed_at", Instant.class),
				new DeletedRows(row.get("raw_payloads", Long.class), row.get("posts", Long.class),
						row.get("metric_snapshots", Long.class), row.get("handle_snapshots", Long.class)),
				row.get("confirmation_code", String.class));
	}
}
