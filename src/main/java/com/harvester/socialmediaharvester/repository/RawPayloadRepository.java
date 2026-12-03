package com.harvester.socialmediaharvester.repository;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.r2dbc.core.Parameter;
import org.springframework.stereotype.Repository;

import com.harvester.socialmediaharvester.model.RawPayload;

import reactor.core.publisher.Mono;

/** Raw Payloads, written by hand: their content is {@code jsonb}, which a plain text parameter can't fill. */
@Repository
public class RawPayloadRepository {

	private final DatabaseClient database;

	public RawPayloadRepository(DatabaseClient database) {
		this.database = database;
	}

	/** Stores the payload and gives it back with its new id. */
	public Mono<RawPayload> save(RawPayload payload) {
		return database.sql("""
				INSERT INTO raw_payload (collection_run_id, handle_id, platform_key, platform_post_id, label, endpoint,
				                         api_version, fetched_at, content)
				VALUES (:run, :handle, :platform, :post, :label, :endpoint, :apiVersion, :fetchedAt,
				        CAST(:content AS jsonb))
				RETURNING id
				""")
				.bind("run", payload.collectionRunId())
				.bind("handle", payload.handleId())
				.bind("platform", payload.platformKey())
				.bind("post", Parameter.fromOrEmpty(payload.platformPostId(), String.class))
				.bind("label", payload.label().name())
				.bind("endpoint", payload.endpoint())
				.bind("apiVersion", payload.apiVersion())
				.bind("fetchedAt", payload.fetchedAt())
				.bind("content", payload.content())
				.map(row -> row.get("id", Long.class))
				.one()
				.map(payload::withId);
	}
}
