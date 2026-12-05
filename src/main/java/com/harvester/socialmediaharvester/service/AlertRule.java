package com.harvester.socialmediaharvester.service;

import java.time.Instant;
import java.util.Set;

import com.harvester.socialmediaharvester.model.AlertKind;
import com.harvester.socialmediaharvester.model.AlertProblem;

import reactor.core.publisher.Flux;

/**
 * Finds one sort of problem with collection or deletion. {@link AlertService} raises an alert for each problem a
 * rule finds and closes the rule's alerts whose problem it no longer finds. A new kind of alert is a new rule bean.
 */
public interface AlertRule {

	/** The kinds of alert this rule raises, and so may close. */
	Set<AlertKind> kinds();

	/** The problems as they stand at the moment. */
	Flux<AlertProblem> problemsAt(Instant now);
}
