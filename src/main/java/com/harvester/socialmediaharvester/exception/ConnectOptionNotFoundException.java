package com.harvester.socialmediaharvester.exception;

/** A Connect Link was asked to connect a Platform it does not offer, such as one no plug-in has. */
public class ConnectOptionNotFoundException extends RuntimeException {

	public ConnectOptionNotFoundException() {
		super("Connect option not found");
	}
}
