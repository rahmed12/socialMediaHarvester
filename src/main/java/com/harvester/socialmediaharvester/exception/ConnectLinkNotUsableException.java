package com.harvester.socialmediaharvester.exception;

/** The Connect Link an owner opened is unknown, expired or cancelled. */
public class ConnectLinkNotUsableException extends RuntimeException {

	public ConnectLinkNotUsableException() {
		super("Connect Link not usable");
	}
}
