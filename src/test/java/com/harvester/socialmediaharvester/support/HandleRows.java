package com.harvester.socialmediaharvester.support;

import java.time.Instant;

import org.springframework.r2dbc.core.DatabaseClient;

import reactor.core.publisher.Mono;

/** Writes a Handle's rows straight into the test database, for a state no API produces yet. */
public final class HandleRows {

	private final DatabaseClient database;

	HandleRows(DatabaseClient database) {
		this.database = database;
	}

	/** Makes the Handle a Stopped Handle, as a Collection Run will when its Platform reports a lasting problem. */
	public Mono<Void> markStopped(long handleId) {
		return database.sql("UPDATE handle SET status = 'STOPPED' WHERE id = :id")
				.bind("id", handleId)
				.then();
	}

	/** Gives the Handle a Completed scheduled run that cost {@code cost} units, without calling the Platform. */
	public Mono<Void> recordCompletedRun(long handleId, int cost, Instant endedAt) {
		return database.sql("""
				INSERT INTO collection_run (handle_id, kind, status, tracking_window_days, cost, posts_collected,
				                            started_at, ended_at)
				VALUES (:id, 'SCHEDULED', 'COMPLETED', 14, :cost, 0, :endedAt, :endedAt)
				""")
				.bind("id", handleId)
				.bind("cost", cost)
				.bind("endedAt", endedAt)
				.then();
	}

	/** Gives the Handle a scheduled run running since {@code startedAt}, as another app instance's would be. */
	public Mono<Void> markRunning(long handleId, Instant startedAt) {
		return database.sql("""
				INSERT INTO collection_run (handle_id, kind, status, tracking_window_days, started_at, claimed_by)
				VALUES (:id, 'SCHEDULED', 'RUNNING', 14, :startedAt, 'another-instance')
				""")
				.bind("id", handleId)
				.bind("startedAt", startedAt)
				.then();
	}
}
