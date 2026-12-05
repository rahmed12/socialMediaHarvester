package com.harvester.socialmediaharvester.model;

/** Why the harvester deleted something, as the Deletion Log records it. */
public enum DeletionReason {
	/** Raw Payloads past their Platform's age, except the latest per Post and Handle (ADR 0006). */
	RAW_PAYLOAD_AGE,
	/** Posts with their Metric Snapshots, and Handle Snapshots, past the Platform's normalized-data cap (ADR 0006). */
	NORMALIZED_DATA_AGE,
	/** A Platform's own cap for plain Handles, such as YouTube's 30 days (ADR 0002). */
	PLAIN_HANDLE_AGE,
	/** Unavailable Posts of a Platform whose rules don't let us keep them (YouTube, ADR 0009). */
	UNAVAILABLE_POSTS,
	/** Everything collected from a Platform, at an Admin's request (a whole-Platform purge). */
	WHOLE_PLATFORM_PURGE,
	/**
	 * The Private Data fetched under a Revoked Authorization, and everything else fetched under it before the
	 * plain-Handle cap (YouTube, ADR 0005).
	 */
	REVOKED_AUTHORIZATION,
	/** The Private Data fetched under a person's Authorizations, at Meta's request on their behalf (#50). */
	DATA_DELETION_REQUEST
}
