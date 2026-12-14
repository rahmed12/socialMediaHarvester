package com.harvester.socialmediaharvester.dto;

import java.time.Instant;

import com.harvester.socialmediaharvester.model.Role;

/** A user account as the Users screen shows it; never its email or password hash. */
public record UserResponse(long id, String username, Role role, boolean disabled, Instant createdAt) {
}
