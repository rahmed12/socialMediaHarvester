package com.harvester.socialmediaharvester.model;

/** The person who signed in to a Platform to grant an Authorization, by the Platform's user id and their name. */
public record PlatformUser(String id, String name) {
}
