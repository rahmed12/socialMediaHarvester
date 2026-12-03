package com.harvester.socialmediaharvester.model;

/**
 * What Handle tables show about a Handle's Authorization, from its latest one: Authorized (Active), Needs reconnect
 * (Expired) or Revoked. A Handle never authorized has no badge.
 */
public enum AuthorizationBadge {
	AUTHORIZED, NEEDS_RECONNECT, REVOKED;

	/** The badge for a Handle whose latest Authorization is in this state; {@code null} for none. */
	public static AuthorizationBadge ofLatest(AuthorizationState state) {
		if (state == null) {
			return null;
		}
		return switch (state) {
			case ACTIVE -> AUTHORIZED;
			case EXPIRED -> NEEDS_RECONNECT;
			case REVOKED -> REVOKED;
			case REPLACED -> null;
		};
	}
}
