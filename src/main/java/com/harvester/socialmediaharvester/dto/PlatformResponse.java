package com.harvester.socialmediaharvester.dto;

/** A Platform: its key, its name and whether it is switched on. */
public record PlatformResponse(String key, String name, boolean enabled) {
}
