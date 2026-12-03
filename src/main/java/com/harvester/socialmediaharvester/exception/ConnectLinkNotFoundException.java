package com.harvester.socialmediaharvester.exception;

/** No Connect Link has this id. */
public class ConnectLinkNotFoundException extends RuntimeException {

	public ConnectLinkNotFoundException() {
		super("Connect Link not found");
	}
}
