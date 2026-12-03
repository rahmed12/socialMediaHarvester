package com.harvester.socialmediaharvester.dto;

import com.harvester.socialmediaharvester.model.Role;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** A new user account, added by an Admin with a temporary password to hand over. */
public record CreateUserRequest(@NotBlank @Email String email,
		@NotBlank @Size(min = PasswordRules.MIN_LENGTH) String temporaryPassword, @NotNull Role role) {

	@Override
	public String toString() {
		return "CreateUserRequest[email=" + email + ", temporaryPassword=****, role=" + role + "]";
	}
}
