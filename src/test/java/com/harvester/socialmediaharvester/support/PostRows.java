package com.harvester.socialmediaharvester.support;

import java.time.Instant;

import org.springframework.r2dbc.core.DatabaseClient;

import reactor.core.publisher.Mono;

/** Writes {@code post} rows straight into the test database, for a state no API produces yet. */
public final class PostRows {

	private final DatabaseClient database;

	PostRows(DatabaseClient database) {
		this.database = database;
	}

	/** Makes the Post an Unavailable Post, as a Collection Run will when its Platform says the Post is gone (#36). */
	public Mono<Void> markUnavailable(String platformPostId, Instant since) {
		return database.sql("UPDATE post SET unavailable_at = :since WHERE platform_post_id = :post")
				.bind("since", since)
				.bind("post", platformPostId)
				.then();
	}
}
