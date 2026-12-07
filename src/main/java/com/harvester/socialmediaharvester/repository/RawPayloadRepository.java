package com.harvester.socialmediaharvester.repository;

import java.time.Instant;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.r2dbc.core.Parameter;
import org.springframework.stereotype.Repository;

import com.harvester.socialmediaharvester.model.DataLabel;
import com.harvester.socialmediaharvester.model.RawPayload;

import io.r2dbc.spi.Readable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Raw Payloads, written and read by hand: their content is {@code jsonb}, which a plain text parameter can't fill.
 * {@link #save} writes it with {@code CAST(:content AS jsonb)}.
 */
@Repository
public class RawPayloadRepository {

	private static final String SELECT_PAYLOADS = """
			SELECT id, collection_run_id, handle_id, platform_key, platform_post_id, label, endpoint, api_version,
			       fetched_at, content::text AS content, authorization_id
			FROM raw_payload""";

	private final DatabaseClient database;

	public RawPayloadRepository(DatabaseClient database) {
		this.database = database;
	}

	/** Stores the payload and gives it back with its new id. */
	public Mono<RawPayload> save(RawPayload payload) {
		return database.sql("""
				INSERT INTO raw_payload (collection_run_id, handle_id, platform_key, platform_post_id, label, endpoint,
				                         api_version, fetched_at, content, authorization_id)
				VALUES (:run, :handle, :platform, :post, :label, :endpoint, :apiVersion, :fetchedAt,
				        CAST(:content AS jsonb), :authorization)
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
				.bind("authorization", Parameter.fromOrEmpty(payload.authorizationId(), Long.class))
				.map(row -> row.get("id", Long.class))
				.one()
				.map(payload::withId);
	}

	/** The Raw Payload the Post was last derived from. */
	public Mono<RawPayload> findLatestOfPost(long postId) {
		return database.sql(SELECT_PAYLOADS
				+ " WHERE id = (SELECT latest_raw_payload_id FROM post WHERE id = :post)")
				.bind("post", postId)
				.map(RawPayloadRepository::rawPayload)
				.one();
	}

	/** Every Raw Payload kept of the Handle, oldest first. */
	public Flux<RawPayload> findAllOfHandle(long handleId) {
		return database.sql(SELECT_PAYLOADS + " WHERE handle_id = :handle ORDER BY id")
				.bind("handle", handleId)
				.map(RawPayloadRepository::rawPayload)
				.all();
	}

	/** Every Raw Payload kept of the Platform, oldest first. */
	public Flux<RawPayload> findAllOfPlatform(String platformKey) {
		return database.sql(SELECT_PAYLOADS + " WHERE platform_key = :platform ORDER BY id")
				.bind("platform", platformKey)
				.map(RawPayloadRepository::rawPayload)
				.all();
	}

	private static RawPayload rawPayload(Readable row) {
		return new RawPayload(row.get("id", Long.class), row.get("collection_run_id", Long.class),
				row.get("handle_id", Long.class), row.get("platform_key", String.class),
				row.get("platform_post_id", String.class), DataLabel.valueOf(row.get("label", String.class)),
				row.get("endpoint", String.class), row.get("api_version", String.class),
				row.get("fetched_at", Instant.class), row.get("content", String.class),
				row.get("authorization_id", Long.class));
	}
}
