package com.harvester.socialmediaharvester.dto;

import com.harvester.socialmediaharvester.model.Username;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** A user account's new username, chosen by an Admin; signing in doesn't change. */
public record RenameUserRequest(@NotNull @Pattern(regexp = Username.PATTERN) String username) {
}
