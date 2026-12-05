package com.harvester.socialmediaharvester.exception;

/**
 * The Platform refused our System Credential, or it isn't set: a Platform outage, not a problem with any one Handle,
 * so no Handle is stopped or refused as unknown. The message names the problem, never the credential's value.
 */
public class SystemCredentialFailedException extends PlatformCallFailedException {

	public SystemCredentialFailedException(String platformName, String problem) {
		super(platformName, platformName + "'s System Credential failed: " + problem, null);
	}
}
