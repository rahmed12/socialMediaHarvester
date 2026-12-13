# An Authorization ends as Expired, Revoked or Replaced, and only Revoked deletes data

An Authorization is Active until it ends in one of three ways. **Expired**: the token stopped working without the owner withdrawing consent; Public Data collection continues and nothing is deleted. **Revoked**: the owner withdrew consent (or Meta's deauthorize callback arrived, or an Admin disconnected or removed the Handle); its tokens are wiped and the Platform's deletion rule applies (YouTube deletes the Private Data fetched under it, and its Public Data falls back to the plain-Handle cap of ADR 0002). **Replaced**: a newer Authorization took over the same Handle; its tokens are wiped and nothing is deleted. Google reports expiry and revocation with the same `invalid_grant` error, so we treat it as Expired and move it to Revoked after a per-Platform number of days without a reconnect, set so that YouTube's 30-day deletion deadline is met (ADR 0009).

This replaces the earlier rule that an Authorized Handle "reverts to a plain Handle and keeps its history", which contradicts YouTube's terms. We rejected deleting on every token failure, because ordinary token expiry would destroy data the owner never asked to remove. We also rejected keeping everything forever, because that breaks YouTube's terms. Each grant is a new Authorization so that Metric Snapshots keep pointing at the Authorization they were fetched under. See [the decision](https://github.com/rahmed12/socialMediaHarvester/issues/12).

## Meta is never asked to revoke

Only YouTube's tokens are revoked at the Platform. Meta's grant is the person's, not one account's: withdrawing it would end every Authorization that person granted, on both Facebook and Instagram.

For the same reason an Admin's Disconnect on Meta (#27) makes the Authorization Revoked but keeps its token sealed, so the Disconnect can be debugged or undone: an Admin can turn it back on once a cheap Meta call shows the token still works; otherwise the owner reconnects through a new Connect Link. Meta's own callbacks, removing the Handle and reconnecting it still wipe the token, since nobody then knows how long it has been stored or when it expires.
