package com.harvester.socialmediaharvester.dto;

import com.harvester.socialmediaharvester.model.Role;

import jakarta.validation.constraints.NotNull;

public record ChangeRoleRequest(@NotNull Role role) {
}
