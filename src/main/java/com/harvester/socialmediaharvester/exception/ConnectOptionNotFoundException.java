package com.harvester.socialmediaharvester.exception;

/** A Connect Link was asked to connect a Platform it does not offer, such as one no plug-in has. */
public final class ConnectOptionNotFoundException extends RuntimeException
		implements ConnectFailureToTellTheOwner {

	public ConnectOptionNotFoundException() {
		super("Connect option not found");
	}

	/** Told as it is: starting the Platform Login again would not fix it. */
	@Override
	public RuntimeException asToldTheOwner(String platformKey) {
		return this;
	}
}
