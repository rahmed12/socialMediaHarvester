package com.harvester.socialmediaharvester.repository;

import java.util.Optional;

import org.springframework.dao.DataIntegrityViolationException;

import io.r2dbc.postgresql.api.PostgresqlException;

/** Which database constraint refused a write, as PostgreSQL names it in its error details. */
public final class ViolatedConstraint {

	private ViolatedConstraint() {
	}

	/** The name of the constraint or unique index PostgreSQL reported, or empty when it reported none. */
	public static Optional<String> nameOf(DataIntegrityViolationException violation) {
		for (Throwable cause = violation; cause != null; cause = cause.getCause()) {
			if (cause instanceof PostgresqlException postgres) {
				return postgres.getErrorDetails().getConstraintName();
			}
		}
		return Optional.empty();
	}
}
