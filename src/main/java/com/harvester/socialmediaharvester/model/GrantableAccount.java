package com.harvester.socialmediaharvester.model;

/**
 * An account the owner may connect after a Platform Login, by its Platform account id and name.
 * Its tokens print as {@value Secret#MASK}.
 *
 * @param tokens its own tokens (a Meta Page token) its Authorization holds; {@code null} if the grant's cover all
 */
public record GrantableAccount(String accountId, String name, OwnerTokens tokens) {

	/** An account read with the grant's own tokens. */
	public GrantableAccount(String accountId, String name) {
		this(accountId, name, null);
	}
}
