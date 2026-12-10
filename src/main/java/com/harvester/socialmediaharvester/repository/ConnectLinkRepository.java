package com.harvester.socialmediaharvester.repository;

import java.time.Instant;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;

import com.harvester.socialmediaharvester.model.ConnectLink;
import com.harvester.socialmediaharvester.model.Secret;

import io.r2dbc.spi.Readable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Connect Links, mapped by hand so the token is read into a {@link Secret} and written from one, without a converter
 * that would let any other {@code Secret} reach a column as plain text.
 */
@Repository
public class ConnectLinkRepository {

	private static final String COLUMNS = "id, token, brand_id, created_at, expires_at, cancelled_at";
	private static final String INSERT_LINK = """
			INSERT INTO connect_link (token, brand_id, created_at, expires_at)
			VALUES (:token, :brandId, :createdAt, :expiresAt)
			RETURNING %s
			""".formatted(COLUMNS);

	private final DatabaseClient database;

	public ConnectLinkRepository(DatabaseClient database) {
		this.database = database;
	}

	public Mono<ConnectLink> create(Secret token, long brandId, Instant createdAt, Instant expiresAt) {
		return database.sql(INSERT_LINK)
				.bind("token", token.reveal())
				.bind("brandId", brandId)
				.bind("createdAt", createdAt)
				.bind("expiresAt", expiresAt)
				.map(ConnectLinkRepository::link)
				.one();
	}

	public Mono<ConnectLink> findById(long id) {
		return database.sql("SELECT " + COLUMNS + " FROM connect_link WHERE id = :id")
				.bind("id", id)
				.map(ConnectLinkRepository::link)
				.one();
	}

	public Mono<ConnectLink> findByToken(String token) {
		return database.sql("SELECT " + COLUMNS + " FROM connect_link WHERE token = :token")
				.bind("token", token)
				.map(ConnectLinkRepository::link)
				.one();
	}

	/** The Brand's Connect Links, newest first. */
	public Flux<ConnectLink> findAllOfBrand(long brandId) {
		return database.sql("SELECT " + COLUMNS
				+ " FROM connect_link WHERE brand_id = :brandId ORDER BY created_at DESC, id DESC")
				.bind("brandId", brandId)
				.map(ConnectLinkRepository::link)
				.all();
	}

	/** Stops the link working from {@code when}; a link cancelled before keeps its first cancellation time. */
	public Mono<Void> cancel(long id, Instant when) {
		return database.sql("UPDATE connect_link SET cancelled_at = COALESCE(cancelled_at, :when) WHERE id = :id")
				.bind("id", id)
				.bind("when", when)
				.then();
	}

	/** A {@code connect_link} row; the columns are {@link #COLUMNS}, also in other repositories' joins. */
	static ConnectLink link(Readable row) {
		return new ConnectLink(row.get("id", Long.class), new Secret(row.get("token", String.class)),
				row.get("brand_id", Long.class), row.get("created_at", Instant.class),
				row.get("expires_at", Instant.class), row.get("cancelled_at", Instant.class));
	}
}
