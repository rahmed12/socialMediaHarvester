package com.harvester.socialmediaharvester.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** A Handle's fixed name, after the account was renamed on its Platform. */
public record HandleNameRequest(@NotBlank @Size(max = 200) String name) {
}
