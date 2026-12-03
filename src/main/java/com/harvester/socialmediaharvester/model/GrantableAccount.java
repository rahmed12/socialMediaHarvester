package com.harvester.socialmediaharvester.model;

/**
 * An account the owner may connect after a Platform Login, by its Platform account id and name.
 *
 * @param tokens the account's own tokens, such as a Meta Page token, which its Authorization holds instead of the
 *        grant's; {@code null} when the grant's tokens cover every account. They print as {@value Secret#MASK}.
 */
public record GrantableAccount(String accountId, String name, OwnerTokens tokens) {

	/** An account read with the grant's own tokens. */
	public GrantableAccount(String accountId, String name) {
		this(accountId, name, null);
	}
}
