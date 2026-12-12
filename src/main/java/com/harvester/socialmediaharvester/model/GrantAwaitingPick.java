package com.harvester.socialmediaharvester.model;

/** A finished Platform Login on the named Platform, waiting for the owner to pick the accounts to connect. */
public record GrantAwaitingPick(String platformName, PlatformGrant grant) {
}
