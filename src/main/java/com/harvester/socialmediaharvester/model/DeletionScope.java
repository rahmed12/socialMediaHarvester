package com.harvester.socialmediaharvester.model;

/** Which of a Platform's data one Deletion Log entry covered. */
public enum DeletionScope {
	/** Every Handle of the Platform. */
	PLATFORM,
	/** The Platform's plain Handles: those without an Active Authorization. */
	PLAIN_HANDLES
}
