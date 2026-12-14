package com.harvester.socialmediaharvester.exception;

/** The Connect Link an owner opened is unknown, expired or cancelled. */
public final class ConnectLinkNotUsableException extends RuntimeException
		implements ConnectFailureToTellTheOwner {

	public ConnectLinkNotUsableException() {
		super("Connect Link not usable");
	}

	/** Told as it is: starting the Platform Login again would not fix it. */
	@Override
	public RuntimeException asToldTheOwner(String platformKey) {
		return this;
	}
}
