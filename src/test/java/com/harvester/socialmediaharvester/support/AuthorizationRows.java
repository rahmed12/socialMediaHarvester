package com.harvester.socialmediaharvester.support;

import java.util.List;

import org.springframework.r2dbc.core.DatabaseClient;

import reactor.core.publisher.Mono;

/** Reads the stored form of Authorizations' tokens, which no API shows, to check how they are kept. */
public final class AuthorizationRows {

	private final DatabaseClient database;

	AuthorizationRows(DatabaseClient database) {
		this.database = database;
	}

	/** One Authorization's tokens exactly as stored; a wiped token is null. */
	public record StoredTokens(String state, byte[] accessToken, byte[] refreshToken) {

		@Override
		public String toString() {
			return "StoredTokens[state=" + state + ", tokens=****]";
		}
	}

	/** The Handle's Authorizations, oldest first. */
	public Mono<List<StoredTokens>> tokensOfHandle(long handleId) {
		return database.sql("""
				SELECT state, access_token, refresh_token FROM handle_authorization
				WHERE handle_id = :handleId ORDER BY id
				""")
				.bind("handleId", handleId)
				.map(row -> new StoredTokens(row.get("state", String.class), row.get("access_token", byte[].class),
						row.get("refresh_token", byte[].class)))
				.all()
				.collectList();
	}
}
