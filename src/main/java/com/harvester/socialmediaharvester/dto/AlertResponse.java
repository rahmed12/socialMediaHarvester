package com.harvester.socialmediaharvester.dto;

import java.time.Instant;

import com.harvester.socialmediaharvester.model.AlertKind;
import com.harvester.socialmediaharvester.model.AlertLevel;
import com.harvester.socialmediaharvester.model.AlertState;

/**
 * One alert on the Alerts screen. {@code handleId} and {@code handleName} are {@code null} for a purge alert.
 */
public record AlertResponse(long id, AlertKind kind, AlertLevel level, AlertState state, Long handleId,
		String handleName, String message, Instant raisedAt, Instant acknowledgedAt, String acknowledgedBy,
		Instant closedAt) {
}
