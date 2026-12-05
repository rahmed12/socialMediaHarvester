package com.harvester.socialmediaharvester.model;

/**
 * A problem an alert rule finds at the moment of a check. The same problem found again has the same kind and
 * subject, so it keeps its alert.
 *
 * @param subject what the problem is about, such as {@code handle:12} or {@code purge:2026-01-01T03:00:00Z}
 * @param handleId the Handle it is about, or {@code null}
 * @param message what is wrong, for the Alerts screen and the Admins' email
 */
public record AlertProblem(AlertKind kind, String subject, Long handleId, String message) {

	/** A problem with one Handle; a Handle has at most one problem of each kind. */
	public static AlertProblem ofHandle(AlertKind kind, long handleId, String message) {
		return new AlertProblem(kind, "handle:" + handleId, handleId, message);
	}
}
