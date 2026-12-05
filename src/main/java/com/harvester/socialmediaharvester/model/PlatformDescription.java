package com.harvester.socialmediaharvester.model;

/** What the app shows about a Platform plug-in: its key, its name and whether it is switched on. */
public record PlatformDescription(String key, String name, boolean enabled) {
}
