package com.harvester.socialmediaharvester.repository;

import java.time.Instant;
import java.time.OffsetDateTime;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;

import com.harvester.socialmediaharvester.model.AuthorizationRecord;
import com.harvester.socialmediaharvester.model.AuthorizationState;

import io.r2dbc.spi.Readable;
import reactor.core.publisher.Flux;

/** A Handle's Authorizations with their Connect Link's Brand, mapped by hand like {@link HandleListRepository}. */
@Repository
public class AuthorizationListRepository {

	private final DatabaseClient database;

	public AuthorizationListRepository(DatabaseClient database) {
		this.database = database;
	}

	/** Newest first; never the tokens. */
	public Flux<AuthorizationRecord> findAllOfHandle(long handleId) {
		return database.sql("""
				SELECT a.id, a.handle_id, a.state, a.granted_by_user_id, a.granted_by_name, a.granted_at, a.ended_at,
				       a.last_verified_at, b.name AS link_brand_name,
				       (l.brand_id IS NOT NULL AND l.brand_id <> h.brand_id) AS link_of_another_brand
				FROM handle_authorization a
				JOIN handle h ON h.id = a.handle_id
				LEFT JOIN connect_link l ON l.id = a.connect_link_id
				LEFT JOIN brand b ON b.id = l.brand_id
				WHERE a.handle_id = :handleId
				ORDER BY a.granted_at DESC, a.id DESC
				""")
				.bind("handleId", handleId)
				.map(AuthorizationListRepository::record)
				.all();
	}

	private static AuthorizationRecord record(Readable row) {
		return new AuthorizationRecord(row.get("id", Long.class), row.get("handle_id", Long.class),
				AuthorizationState.valueOf(row.get("state", String.class)), row.get("granted_by_user_id", String.class),
				row.get("granted_by_name", String.class), instantOf(row, "granted_at"), instantOf(row, "ended_at"),
				instantOf(row, "last_verified_at"), row.get("link_brand_name", String.class),
				Boolean.TRUE.equals(row.get("link_of_another_brand", Boolean.class)));
	}

	private static Instant instantOf(Readable row, String column) {
		OffsetDateTime value = row.get(column, OffsetDateTime.class);
		return value == null ? null : value.toInstant();
	}
}
