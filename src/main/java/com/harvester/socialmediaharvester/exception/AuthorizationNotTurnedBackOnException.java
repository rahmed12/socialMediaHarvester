package com.harvester.socialmediaharvester.exception;

/**
 * An Admin asked to turn a Revoked Authorization back on, and it can't be: it kept no token, its Handle has a newer
 * Authorization, or the Platform no longer accepts its token. Each reason says what to do instead.
 */
public class AuthorizationNotTurnedBackOnException extends RuntimeException {

	/** Why not, with what the Admin is told. */
	public enum Reason {

		NO_KEPT_TOKEN("Only a Revoked Instagram or Facebook Authorization that kept its token can be turned back on. "
				+ "Reconnect the Handle through a new Connect Link."),
		NEWER_AUTHORIZATION("The Handle already has a newer Authorization."),
		TOKEN_NOT_ACCEPTED("Meta no longer accepts this Authorization's token. Reconnect the Handle through a new "
				+ "Connect Link.");

		private final String detail;

		Reason(String detail) {
			this.detail = detail;
		}
	}

	private final transient Reason reason;

	public AuthorizationNotTurnedBackOnException(long id, Reason reason) {
		super("Authorization " + id + " not turned back on: " + reason);
		this.reason = reason;
	}

	/** What the Admin is told. */
	public String detail() {
		return reason.detail;
	}
}
