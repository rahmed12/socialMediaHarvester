package com.harvester.socialmediaharvester.exception;

/**
 * A failure at the end of a Platform Login that the owner hears about on the Connect problem page; any other stays an
 * error. Sealed, so this list is the one place that decides which failures those are.
 */
public sealed interface ConnectFailureToTellTheOwner permits ConnectLinkNotUsableException,
		ConnectOptionNotFoundException, PlatformSwitchedOffException, RetryablePlatformLoginFailure {

	/** The failure as the problem page tells it, for the Platform Login it ended. */
	RuntimeException asToldTheOwner(String platformKey);
}
