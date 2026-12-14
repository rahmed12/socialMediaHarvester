package com.harvester.socialmediaharvester.dto;

import java.util.List;

import com.harvester.socialmediaharvester.model.Permission;
import com.harvester.socialmediaharvester.model.Role;

/** Who is signed in and what they may do, so the frontend shows only what the server will allow (ADR 0016). */
public record CurrentUserResponse(String email, Role role, List<Permission> permissions) {
}
