package com.harvester.socialmediaharvester.support;

import java.time.Instant;

import org.springframework.r2dbc.core.DatabaseClient;

import com.harvester.socialmediaharvester.model.Role;

import reactor.core.publisher.Mono;

/**
 * Writes {@code user_account} rows straight to the test database, for states the user-account module would not make.
 * SQL, not the repository, so only main code's own module touches the repository.
 */
public final class UserAccountRows {

	private final DatabaseClient database;

	UserAccountRows(DatabaseClient database) {
		this.database = database;
	}

	/** Inserts a row as given: the hash is stored unchecked, so it need not be a real one. */
	public Mono<Void> insert(String email, String username, String passwordHash, Role role, Instant createdAt) {
		return database.sql("INSERT INTO user_account (email, username, password_hash, role, created_at) "
				+ "VALUES (:email, :username, :passwordHash, :role, :createdAt)")
				.bind("email", email)
				.bind("username", username)
				.bind("passwordHash", passwordHash)
				.bind("role", role.name())
				.bind("createdAt", createdAt)
				.then();
	}

	/** Deletes the row with exactly this email and emits how many rows went. */
	public Mono<Long> delete(String email) {
		return database.sql("DELETE FROM user_account WHERE email = :email")
				.bind("email", email)
				.fetch().rowsUpdated();
	}

	/** Deletes every row, the first Admin's included. */
	public Mono<Void> deleteAll() {
		return database.sql("DELETE FROM user_account").then();
	}
}
