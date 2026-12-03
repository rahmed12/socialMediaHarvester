package com.harvester.socialmediaharvester.repository;

import java.time.Instant;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.r2dbc.core.Parameter;
import org.springframework.stereotype.Repository;

import com.harvester.socialmediaharvester.model.DataLabel;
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

	/** The Raw Payload the Post was last derived from. */
	public Mono<RawPayload> findLatestOfPost(long postId) {
		return database.sql("""
				SELECT r.id, r.collection_run_id, r.handle_id, r.platform_key, r.platform_post_id, r.label,
				       r.endpoint, r.api_version, r.fetched_at, CAST(r.content AS text) AS content
				FROM post p JOIN raw_payload r ON r.id = p.latest_raw_payload_id
				WHERE p.id = :post
				""")
				.bind("post", postId)
				.map(row -> new RawPayload(row.get("id", Long.class), row.get("collection_run_id", Long.class),
						row.get("handle_id", Long.class), row.get("platform_key", String.class),
						row.get("platform_post_id", String.class), DataLabel.valueOf(row.get("label", String.class)),
						row.get("endpoint", String.class), row.get("api_version", String.class),
						row.get("fetched_at", Instant.class), row.get("content", String.class)))
				.one();
	}
}
