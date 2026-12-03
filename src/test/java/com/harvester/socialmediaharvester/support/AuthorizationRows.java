package com.harvester.socialmediaharvester.support;

import java.time.Instant;
import java.util.List;

import org.springframework.r2dbc.core.DatabaseClient;

import com.harvester.socialmediaharvester.model.Secret;
import com.harvester.socialmediaharvester.security.TokenEncryptor;

import reactor.core.publisher.Mono;

/**
 * Reads the stored form of Authorizations' tokens, which no API shows, to check how they are kept, and writes an
 * Active Authorization directly for tests about what Collection Runs do with one, or without its Platform
 * Login when a test needs only an Authorized Handle.
 */
public final class AuthorizationRows {

	private final DatabaseClient database;
	private final TokenEncryptor encryptor;

	AuthorizationRows(DatabaseClient database, TokenEncryptor encryptor) {
		this.database = database;
		this.encryptor = encryptor;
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

	/**
	 * Makes the Handle an Authorized Handle, as an owner's grant through a Connect Link would, with these tokens
	 * sealed as the app seals them. Gives the Authorization's id.
	 */
	public long authorize(long handleId, String accessToken, String refreshToken, Instant accessTokenExpiresAt) {
		// Test setup, on the JUnit thread.
		return database.sql("""
				INSERT INTO handle_authorization (handle_id, state, granted_by_user_id, granted_by_name, granted_at,
				                                  access_token, refresh_token, access_token_expires_at)
				VALUES (:handleId, 'ACTIVE', '110248495921238986420', 'Jane Owner', :grantedAt, :accessToken,
				        :refreshToken, :expiresAt)
				RETURNING id
				""")
				.bind("handleId", handleId)
				.bind("grantedAt", TestClock.START)
				.bind("accessToken", encryptor.encrypt(new Secret(accessToken)))
				.bind("refreshToken", encryptor.encrypt(new Secret(refreshToken)))
				.bind("expiresAt", accessTokenExpiresAt)
				.map(row -> row.get("id", Long.class))
				.one()
				.block();
	}

	/** Whether the Handle's Active Authorization now holds this access token; a boolean, so no token is printed. */
	public boolean activeAccessTokenIs(long handleId, String accessToken) {
		// Read on the JUnit thread, after the request has ended.
		byte[] stored = database.sql("""
				SELECT access_token FROM handle_authorization WHERE handle_id = :handleId AND state = 'ACTIVE'
				""")
				.bind("handleId", handleId)
				.map(row -> row.get("access_token", byte[].class))
				.one()
				.block();
		return stored != null && accessToken.equals(encryptor.decrypt(stored).reveal());
	}

	/** Makes the Handle an Authorized Handle: an Active Authorization without tokens, as no Platform Login grants. */
	public Mono<Void> insertActive(long handleId, Instant grantedAt) {
		return database.sql("""
				INSERT INTO handle_authorization (handle_id, state, granted_by_user_id, granted_by_name, granted_at)
				VALUES (:handleId, 'ACTIVE', 'owner-for-tests', 'Owner for tests', :grantedAt)
				""")
				.bind("handleId", handleId)
				.bind("grantedAt", grantedAt)
				.then();
	}
}
