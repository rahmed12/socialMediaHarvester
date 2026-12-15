package com.harvester.socialmediaharvester.model;

import java.time.Instant;

/**
 * A problem with collection or deletion that Operators and Admins should know about (#43).
 *
 * @param handleId the Handle it is about, or {@code null} (a purge)
 * @param handleName that Handle's name, or {@code null}
 * @param acknowledgedBy the username of the member who acknowledged it, or {@code null}
 * @param emailedAt when the Admins were emailed about it, or {@code null}
 */
public record Alert(Long id, AlertKind kind, String subject, Long handleId, String handleName, String message,
		AlertState state, Instant raisedAt, Instant acknowledgedAt, String acknowledgedBy, Instant closedAt,
		Instant emailedAt) {
}
