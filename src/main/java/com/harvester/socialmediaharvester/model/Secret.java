package com.harvester.socialmediaharvester.model;

import java.util.Objects;

import com.fasterxml.jackson.annotation.JsonValue;

/**
 * A secret value (a password, a token, a Platform key). Its text form, in logs, exceptions and JSON, is always
 * {@value #MASK}; only {@link #reveal()} gives the value, for the one call that has to send it.
 */
public final class Secret {

	public static final String MASK = "****";

	private final String value;

	/** Also how configuration binds a secret from its text. */
	public Secret(String value) {
		this.value = value;
	}

	public String reveal() {
		return value;
	}

	@Override
	@JsonValue
	public String toString() {
		return MASK;
	}

	@Override
	public boolean equals(Object other) {
		return other instanceof Secret secret && Objects.equals(value, secret.value);
	}

	@Override
	public int hashCode() {
		return Objects.hashCode(value);
	}
}
