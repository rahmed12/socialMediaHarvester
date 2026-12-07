package com.harvester.socialmediaharvester.repository;

import java.time.Instant;
import java.time.OffsetDateTime;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;

import com.harvester.socialmediaharvester.model.AuthorizationRecord;
import com.harvester.socialmediaharvester.model.AuthorizationState;

import io.r2dbc.spi.Readable;
import reactor.core.publisher.Flux;

/**
 * Authorizations with their Handle, Brand and Connect Link's Brand, never the tokens; mapped by hand like
 * {@link HandleListRepository}.
 */
@Repository
public class AuthorizationListRepository {

	private static final String AUTHORIZATIONS = """
			SELECT a.id, a.handle_id, h.name AS handle_name, h.brand_id, hb.name AS brand_name, h.platform_key,
			       a.state, a.granted_by_user_id, a.granted_by_name, a.granted_at, a.ended_at, a.last_verified_at,
			       a.revoked_at, b.name AS link_brand_name,
			       (l.brand_id IS NOT NULL AND l.brand_id <> h.brand_id) AS link_of_another_brand,
			       (a.state = 'REVOKED' AND a.access_token IS NOT NULL) AS can_turn_back_on
			FROM handle_authorization a
			JOIN handle h ON h.id = a.handle_id
			JOIN brand hb ON hb.id = h.brand_id
			LEFT JOIN connect_link l ON l.id = a.connect_link_id
			LEFT JOIN brand b ON b.id = l.brand_id
			""";

	private static final String NEWEST_FIRST = " ORDER BY a.granted_at DESC, a.id DESC";

	private final DatabaseClient database;

	public AuthorizationListRepository(DatabaseClient database) {
		this.database = database;
	}

	/** The Handle's Authorizations, newest first. */
	public Flux<AuthorizationRecord> findAllOfHandle(long handleId) {
		return database.sql(AUTHORIZATIONS + " WHERE a.handle_id = :handleId" + NEWEST_FIRST)
				.bind("handleId", handleId)
				.map(AuthorizationListRepository::record)
				.all();
	}

	/** Every Authorization, removed Handles' included, newest first. */
	public Flux<AuthorizationRecord> findAll() {
		return database.sql(AUTHORIZATIONS + NEWEST_FIRST)
				.map(AuthorizationListRepository::record)
				.all();
	}

	/** Every Expired Authorization, the longest Expired first. */
	public Flux<AuthorizationRecord> findExpired() {
		return database.sql(AUTHORIZATIONS + " WHERE a.state = 'EXPIRED' ORDER BY a.ended_at, a.id")
				.map(AuthorizationListRepository::record)
				.all();
	}

	private static AuthorizationRecord record(Readable row) {
		return new AuthorizationRecord(row.get("id", Long.class), row.get("handle_id", Long.class),
				row.get("handle_name", String.class), row.get("brand_id", Long.class),
				row.get("brand_name", String.class), row.get("platform_key", String.class),
				AuthorizationState.valueOf(row.get("state", String.class)), row.get("granted_by_user_id", String.class),
				row.get("granted_by_name", String.class), instantOf(row, "granted_at"), instantOf(row, "ended_at"),
				instantOf(row, "last_verified_at"), instantOf(row, "revoked_at"),
				row.get("link_brand_name", String.class),
				Boolean.TRUE.equals(row.get("link_of_another_brand", Boolean.class)),
				Boolean.TRUE.equals(row.get("can_turn_back_on", Boolean.class)));
	}

	private static Instant instantOf(Readable row, String column) {
		OffsetDateTime value = row.get(column, OffsetDateTime.class);
		return value == null ? null : value.toInstant();
	}
}
