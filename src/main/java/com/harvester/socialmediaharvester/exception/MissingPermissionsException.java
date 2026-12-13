package com.harvester.socialmediaharvester.exception;

import java.util.List;

/** The owner left out permissions the Platform Login needs, so no Authorization is made. */
public final class MissingPermissionsException extends RuntimeException
		implements RetryablePlatformLoginFailure {

	private final List<String> missingPermissions;

	/** @param missingPermissions each permission left out, worded as the owner saw it on the consent page */
	public MissingPermissionsException(List<String> missingPermissions) {
		super("Required permissions not granted");
		this.missingPermissions = List.copyOf(missingPermissions);
	}

	public List<String> missingPermissions() {
		return missingPermissions;
	}
}
