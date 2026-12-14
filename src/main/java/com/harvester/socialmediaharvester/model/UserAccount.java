package com.harvester.socialmediaharvester.model;

import java.time.Instant;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

/**
 * A member of our team who signs in with their email and is shown by their username. A disabled account stays, so
 * past actions stay attributable.
 */
@Table("user_account")
public record UserAccount(@Id Long id, String email, String username, String passwordHash, Role role,
		Instant createdAt, boolean disabled) {

	public UserAccount withRole(Role newRole) {
		return new UserAccount(id, email, username, passwordHash, newRole, createdAt, disabled);
	}

	public UserAccount withUsername(String newUsername) {
		return new UserAccount(id, email, newUsername, passwordHash, role, createdAt, disabled);
	}

	public UserAccount withPasswordHash(String newPasswordHash) {
		return new UserAccount(id, email, username, newPasswordHash, role, createdAt, disabled);
	}

	public UserAccount asDisabled() {
		return new UserAccount(id, email, username, passwordHash, role, createdAt, true);
	}

	@Override
	public String toString() {
		return "UserAccount[id=" + id + ", email=" + email + ", username=" + username + ", role=" + role
				+ ", disabled=" + disabled + "]";
	}
}
