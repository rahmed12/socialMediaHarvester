package com.harvester.socialmediaharvester.model;

import java.util.List;
import java.util.Optional;

/**
 * What a finished Platform Login brings back: who granted it, their tokens and the accounts they may connect. Each
 * account the owner then picks becomes an Authorization; the others store nothing.
 *
 * @param tokens the owner's tokens, or {@code null} when every account carries its own and the owner's aren't kept
 *        (Meta's user token: each Instagram account is read with its Page's token)
 */
public record PlatformGrant(PlatformUser grantedBy, OwnerTokens tokens, List<GrantableAccount> accounts) {

	public Optional<GrantableAccount> account(String accountId) {
		return accounts.stream().filter(account -> account.accountId().equals(accountId)).findFirst();
	}

	/** The tokens the account's Authorization holds: its own when it has them, otherwise the owner's. */
	public OwnerTokens tokensFor(GrantableAccount account) {
		return account.tokens() != null ? account.tokens() : tokens;
	}
}
