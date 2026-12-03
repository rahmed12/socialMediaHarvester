package com.harvester.socialmediaharvester.model;

/** Which of a Platform's data one Deletion Log entry covered. */
public enum DeletionScope {
	/** Every Handle of the Platform. */
	PLATFORM,
	/** The Platform's plain Handles: those without an Active or Expired Authorization. */
	PLAIN_HANDLES,
	/** What was fetched under the Platform's Revoked Authorizations. */
	REVOKED_AUTHORIZATIONS,
	/** What was fetched under the Authorizations one person granted, named in a Data Deletion Request. */
	PERSONS_AUTHORIZATIONS
}
