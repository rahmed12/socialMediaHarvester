package com.harvester.socialmediaharvester.repository;

import java.time.Instant;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;

import com.harvester.socialmediaharvester.model.PurgeRun;
import com.harvester.socialmediaharvester.model.PurgeRunStatus;

import io.r2dbc.spi.Readable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** The daily purge's due times and what became of each; one row per due time. */
@Repository
public class PurgeRunRepository {

	private static final String SELECT_RUNS = "SELECT id, scheduled_for, status, started_at, ended_at, failure "
			+ "FROM purge_run";

	private final DatabaseClient database;

	public PurgeRunRepository(DatabaseClient database) {
		this.database = database;
	}

	/**
	 * Claims the due time and starts its purge. Emits nothing when the due time already has a row, so two checks
	 * at once can't both purge.
	 */
	public Mono<PurgeRun> start(Instant scheduledFor, Instant startedAt) {
		return database.sql("""
				INSERT INTO purge_run (scheduled_for, status, started_at) VALUES (:scheduledFor, 'RUNNING', :startedAt)
				ON CONFLICT (scheduled_for) DO NOTHING
				RETURNING id, scheduled_for, status, started_at, ended_at, failure
				""")
				.bind("scheduledFor", scheduledFor)
				.bind("startedAt", startedAt)
				.map(PurgeRunRepository::purgeRun)
				.one();
	}

	/** Records a due time that passed without a purge. */
	public Mono<Void> missed(Instant scheduledFor) {
		return database.sql("""
				INSERT INTO purge_run (scheduled_for, status) VALUES (:scheduledFor, 'MISSED')
				ON CONFLICT (scheduled_for) DO NOTHING
				""")
				.bind("scheduledFor", scheduledFor)
				.then();
	}

	/** Ends a running purge as Succeeded, or as Failed with the kind of error. */
	public Mono<PurgeRun> end(long id, PurgeRunStatus status, Instant endedAt, String failure) {
		DatabaseClient.GenericExecuteSpec statement = database.sql("""
				UPDATE purge_run SET status = :status, ended_at = :endedAt, failure = :failure WHERE id = :id
				RETURNING id, scheduled_for, status, started_at, ended_at, failure
				""")
				.bind("id", id)
				.bind("status", status.name())
				.bind("endedAt", endedAt);
		statement = failure == null ? statement.bindNull("failure", String.class) : statement.bind("failure", failure);
		return statement.map(PurgeRunRepository::purgeRun).one();
	}

	/** The latest due time with a row, whatever became of it. */
	public Mono<PurgeRun> findLatestScheduled() {
		return database.sql(SELECT_RUNS + " ORDER BY scheduled_for DESC LIMIT 1")
				.map(PurgeRunRepository::purgeRun)
				.one();
	}

	/** The latest due times, newest first. */
	public Flux<PurgeRun> findLatest(int count) {
		return database.sql(SELECT_RUNS + " ORDER BY scheduled_for DESC LIMIT :count")
				.bind("count", count)
				.map(PurgeRunRepository::purgeRun)
				.all();
	}

	private static PurgeRun purgeRun(Readable row) {
		return new PurgeRun(row.get("id", Long.class), row.get("scheduled_for", Instant.class),
				PurgeRunStatus.valueOf(row.get("status", String.class)), row.get("started_at", Instant.class),
				row.get("ended_at", Instant.class), row.get("failure", String.class));
	}
}
