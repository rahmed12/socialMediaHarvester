package com.harvester.socialmediaharvester.support;

import org.springframework.r2dbc.core.DatabaseClient;

import reactor.core.publisher.Mono;

/** Writes {@code handle} rows straight into the test database, for a state no API produces yet. */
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
}
