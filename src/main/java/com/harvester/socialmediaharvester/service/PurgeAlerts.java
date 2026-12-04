package com.harvester.socialmediaharvester.service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import com.harvester.socialmediaharvester.config.AlertProperties;
import com.harvester.socialmediaharvester.config.PurgeProperties;
import com.harvester.socialmediaharvester.model.AlertKind;
import com.harvester.socialmediaharvester.model.AlertProblem;
import com.harvester.socialmediaharvester.model.PurgeRun;
import com.harvester.socialmediaharvester.model.PurgeRunStatus;
import com.harvester.socialmediaharvester.model.PurgeSchedule;
import com.harvester.socialmediaharvester.repository.AlertRepository;
import com.harvester.socialmediaharvester.repository.PurgeRunRepository;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * A daily purge (ADR 0009) that failed or didn't run, until a later purge succeeds. A due time counts as missed once
 * it is recorded Missed, or once {@code purge-overdue-after} has passed with no record of it starting; with no
 * purge recorded at all, due times count from the app's start, when its purge timer runs. A purge still recorded running
 * {@code purge-running-too-long-after} it started counts as failed: its app instance stopped mid-purge. A problem
 * that cleared before any check saw it (a purge missed while the app was down, then a successful one) still gets
 * its alert, so the Admins hear of it; the next check closes it.
 */
@Service
public class PurgeAlerts implements AlertRule {

	/** Purge due times looked at: two weeks of them. */
	private static final int RECENT_DUE_TIMES = 14;

	private final PurgeRunRepository purgeRuns;
	private final AlertRepository alerts;
	private final PurgeSchedule schedule;
	private final AlertProperties settings;
	/** When the app started, if its purge timer runs; {@code null} when it doesn't. */
	private final Instant appStartedAt;

	public PurgeAlerts(PurgeRunRepository purgeRuns, AlertRepository alerts, PurgeProperties purgeSettings,
			AlertProperties settings, Clock clock) {
		this.purgeRuns = purgeRuns;
		this.alerts = alerts;
		this.schedule = new PurgeSchedule(purgeSettings.hourUtc());
		this.settings = settings;
		this.appStartedAt = purgeSettings.timerEnabled() ? clock.instant() : null;
	}

	@Override
	public Set<AlertKind> kinds() {
		return Set.of(AlertKind.PURGE_FAILED, AlertKind.PURGE_MISSED);
	}

	@Override
	public Flux<AlertProblem> problemsAt(Instant now) {
		Mono<Set<String>> everRaised = alerts.findSubjectsEverRaised(AlertKind.PURGE_FAILED)
				.concatWith(alerts.findSubjectsEverRaised(AlertKind.PURGE_MISSED))
				.collect(Collectors.toSet());
		return Mono.zip(purgeRuns.findLatest(RECENT_DUE_TIMES).collectList(), everRaised)
				.flatMapIterable(found -> problems(found.getT1(), found.getT2(), now));
	}

	private List<AlertProblem> problems(List<PurgeRun> newestFirst, Set<String> everRaised, Instant now) {
		Instant lastSucceeded = newestFirst.stream()
				.filter(run -> run.status() == PurgeRunStatus.SUCCEEDED)
				.map(PurgeRun::scheduledFor)
				.findFirst()
				.orElse(null);
		List<AlertProblem> problems = new ArrayList<>();
		for (PurgeRun run : newestFirst) {
			boolean uncleared = lastSucceeded == null || run.scheduledFor().isAfter(lastSucceeded);
			boolean unheardOf = !everRaised.contains(subject(run.scheduledFor()));
			if (run.status() == PurgeRunStatus.FAILED && (uncleared || unheardOf)) {
				problems.add(failed(run));
			}
			if (run.status() == PurgeRunStatus.RUNNING && uncleared
					&& !now.isBefore(run.startedAt().plus(settings.purgeRunningTooLongAfter()))) {
				problems.add(stillRunning(run));
			}
			if (run.status() == PurgeRunStatus.MISSED && (uncleared || unheardOf)) {
				problems.add(missed(run.scheduledFor()));
			}
		}
		if (!newestFirst.isEmpty()) {
			problems.addAll(overdueAfter(newestFirst.getFirst().scheduledFor(), now));
		}
		else if (appStartedAt != null) {
			problems.addAll(overdueAfter(schedule.latestDueAt(appStartedAt), now));
		}
		return problems;
	}

	/** Due times after the latest recorded one that have gone unstarted for too long. */
	private List<AlertProblem> overdueAfter(Instant latestRecorded, Instant now) {
		List<AlertProblem> overdue = new ArrayList<>();
		Instant latestDue = schedule.latestDueAt(now);
		for (Instant due = schedule.dueAfter(latestRecorded); !due.isAfter(latestDue); due = schedule.dueAfter(due)) {
			if (!now.isBefore(due.plus(settings.purgeOverdueAfter()))) {
				overdue.add(missed(due));
			}
		}
		return overdue;
	}

	private static AlertProblem failed(PurgeRun run) {
		return new AlertProblem(AlertKind.PURGE_FAILED, subject(run.scheduledFor()), null, "The daily purge due at "
				+ run.scheduledFor() + " failed (" + run.failure() + "). YouTube's deletion deadlines are at stake "
				+ "until a purge succeeds.");
	}

	private static AlertProblem stillRunning(PurgeRun run) {
		return new AlertProblem(AlertKind.PURGE_FAILED, subject(run.scheduledFor()), null, "The daily purge due at "
				+ run.scheduledFor() + " has been still running since " + run.startedAt()
				+ ", so it stopped without finishing. YouTube's deletion deadlines are at stake until a purge succeeds.");
	}

	private static AlertProblem missed(Instant due) {
		return new AlertProblem(AlertKind.PURGE_MISSED, subject(due), null, "The daily purge due at " + due
				+ " didn't run. YouTube's deletion deadlines are at stake until a purge succeeds.");
	}

	private static String subject(Instant due) {
		return "purge:" + due;
	}
}
