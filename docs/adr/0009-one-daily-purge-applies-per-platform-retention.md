# One daily purge job applies per-Platform retention; YouTube Frozen Posts are deleted unless Authorized

A single scheduled purge job, owned by the core, applies every retention and deletion rule once a day, and also carries out Data Deletion Requests and an Admin's whole-Platform purge. Deletions asked for on demand wait for its next run rather than having timers of their own, because every Platform deadline is at least 24 hours away. Each run writes what it deleted, never the content, to the Deletion Log.

On YouTube, Frozen Posts of plain Handles are **deleted** once YouTube's 30-day cap passes rather than refreshed monthly. That leaves plain YouTube Handles little history, but costs no quota and needs no extra job. Authorized YouTube Handles fetch even their Public Data with the owner's token, so it counts as Authorized Data and may be kept while the Authorization is Active. Their Frozen Posts get a **Retention Refresh** within 30 days, because YouTube still requires metadata to be refreshed and the video's existence to be checked every 30 days. A Stopped Handle is not collected but keeps its Private Data, so its Frozen Posts still get Retention Refreshes while its Authorization is Active.

A Handle whose Authorization is Expired gets no Retention Refresh: there is no owner's token to refresh with. Its last refresh can then be well over 30 days old before the Authorization becomes Revoked and the purge deletes the data. We accept that gap rather than refresh through the System Credential, which would fetch no Private Data. The wait before Expired becomes Revoked, plus at most a day until the purge runs, still keeps YouTube's 30-day "token can't be refreshed" deletion deadline.

Removing a Handle does not delete its data; it ages out under these rules. A Meta Data Deletion Request deletes everything read with the tokens of the person's Authorizations, Public Data as well as Private; only what the System Credential collected stays.

See [the decision](https://github.com/rahmed12/socialMediaHarvester/issues/13). Builds on ADR 0002, 0005 and 0006.
