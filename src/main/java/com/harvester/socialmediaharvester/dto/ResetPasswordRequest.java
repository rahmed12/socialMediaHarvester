package com.harvester.socialmediaharvester.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** A new temporary password for someone locked out, handed over by the Admin. */
public record ResetPasswordRequest(@NotBlank @Size(min = PasswordRules.MIN_LENGTH) String temporaryPassword) {

	@Override
	public String toString() {
		return "ResetPasswordRequest[temporaryPassword=****]";
	}
}
