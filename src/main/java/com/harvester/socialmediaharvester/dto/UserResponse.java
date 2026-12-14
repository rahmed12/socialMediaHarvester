package com.harvester.socialmediaharvester.dto;

import java.time.Instant;

import com.harvester.socialmediaharvester.model.Role;

/** A user account as the Users screen shows it; never its password hash. */
public record UserResponse(long id, String email, String username, Role role, boolean disabled, Instant createdAt) {
}
