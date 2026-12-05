package com.harvester.socialmediaharvester.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** A Brand's name, for a new Brand or a rename. */
public record BrandNameRequest(@NotBlank @Size(max = 200) String name) {
}
