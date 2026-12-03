package com.harvester.socialmediaharvester.model;

/** An account the owner may connect after a Platform Login, by its Platform account id and name. */
public record GrantableAccount(String accountId, String name) {
}
