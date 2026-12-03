package com.harvester.socialmediaharvester.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** A Handle to add to a Brand: the Platform's key and the Handle's name there, such as {@code @NBA}. */
public record AddHandleRequest(@NotBlank String platform, @NotBlank @Size(max = 200) String name) {
}
