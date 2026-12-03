package com.harvester.socialmediaharvester.exception;

/**
 * The Platform knows the account, or may, but the app may not collect it yet, such as a Facebook Page we don't own
 * while {@code facebook.public-pages-enabled} is off. The message says why in words a person can act on.
 */
public class AccountNotCollectableException extends RuntimeException {

	public AccountNotCollectableException(String reason) {
		super(reason);
	}
}
