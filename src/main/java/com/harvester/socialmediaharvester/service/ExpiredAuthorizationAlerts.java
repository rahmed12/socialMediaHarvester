package com.harvester.socialmediaharvester.service;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Set;

import org.springframework.stereotype.Service;

import com.harvester.socialmediaharvester.model.AlertKind;
import com.harvester.socialmediaharvester.model.AlertProblem;
import com.harvester.socialmediaharvester.model.AuthorizationRecord;

import reactor.core.publisher.Flux;

/**
 * An Expired Authorization, with the countdown to the day it becomes Revoked, so the team can get the owner to
 * reconnect in time. It clears once the Authorization is reconnected (Replaced) or Revoked.
 */
@Service
public class ExpiredAuthorizationAlerts implements AlertRule {

	private final AuthorizationService authorizations;
	private final PlatformRegistry platforms;

	public ExpiredAuthorizationAlerts(AuthorizationService authorizations, PlatformRegistry platforms) {
		this.authorizations = authorizations;
		this.platforms = platforms;
	}

	@Override
	public Set<AlertKind> kinds() {
		return Set.of(AlertKind.EXPIRED_AUTHORIZATION);
	}

	@Override
	public Flux<AlertProblem> problemsAt(Instant now) {
		return authorizations.findExpired().map(authorization -> problem(authorization, now));
	}

	private AlertProblem problem(AuthorizationRecord authorization, Instant now) {
		Instant revokesAt = authorizations.revokesAt(authorization);
		return new AlertProblem(AlertKind.EXPIRED_AUTHORIZATION, "authorization:" + authorization.id(),
				authorization.handleId(), "The Authorization of " + authorization.handleName() + " ("
						+ platforms.displayName(authorization.platformKey()) + ") is Expired since "
						+ dayOf(authorization.endedAt()) + ": the owner's token stopped working. It becomes Revoked on "
						+ dayOf(revokesAt) + ", " + countdown(now, revokesAt)
						+ ", unless the owner reconnects through a new Connect Link.");
	}

	private static LocalDate dayOf(Instant instant) {
		return LocalDate.ofInstant(instant, ZoneOffset.UTC);
	}

	/** Whole days left, a started day counted as one. */
	private static String countdown(Instant now, Instant revokesAt) {
		long days = Duration.between(now, revokesAt).plusDays(1).minusNanos(1).toDays();
		return days <= 0 ? "at the next check" : days == 1 ? "in 1 day" : "in " + days + " days";
	}
}
