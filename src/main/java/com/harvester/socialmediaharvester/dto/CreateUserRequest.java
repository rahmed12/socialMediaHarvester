package com.harvester.socialmediaharvester.dto;

import com.harvester.socialmediaharvester.model.Role;
import com.harvester.socialmediaharvester.model.Username;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** A new user account, added by an Admin with its username and a temporary password to hand over. */
public record CreateUserRequest(@NotBlank @Email String email,
		@NotNull @Pattern(regexp = Username.PATTERN) String username,
		@NotBlank @Size(min = PasswordRules.MIN_LENGTH) String temporaryPassword, @NotNull Role role) {

	@Override
	public String toString() {
		return "CreateUserRequest[email=" + email + ", username=" + username + ", temporaryPassword=****, role=" + role
				+ "]";
	}
}
