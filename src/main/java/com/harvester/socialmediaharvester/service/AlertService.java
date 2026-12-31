package com.harvester.socialmediaharvester.service;

import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.harvester.socialmediaharvester.client.MailClient;
import com.harvester.socialmediaharvester.config.AlertProperties;
import com.harvester.socialmediaharvester.exception.AlertClosedException;
import com.harvester.socialmediaharvester.exception.AlertNotFoundException;
import com.harvester.socialmediaharvester.model.Alert;
import com.harvester.socialmediaharvester.model.AlertKind;
import com.harvester.socialmediaharvester.model.AlertProblem;
import com.harvester.socialmediaharvester.repository.AlertRepository;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * The alerts module (#43): raises an alert per problem each {@link AlertRule} reports and closes those that cleared.
 * Emails every Admin about open alerts whose level calls for it; Operators and Admins acknowledge them.
 */
@Service
public class AlertService {

	private static final Logger log = LoggerFactory.getLogger(AlertService.class);

	private final List<AlertRule> rules;
	private final AlertRepository alerts;
	private final UserAccountService accounts;
	private final MailClient mail;
	private final AlertProperties settings;
	private final Clock clock;

	public AlertService(List<AlertRule> rules, AlertRepository alerts, UserAccountService accounts, MailClient mail,
			AlertProperties settings, Clock clock) {
		this.rules = List.copyOf(rules);
		this.alerts = alerts;
		this.accounts = accounts;
		this.mail = mail;
		this.settings = settings;
		this.clock = clock;
	}

	/**
	 * Raises an alert for every new problem, closes the alerts whose problem is gone and emails the Admins about new
	 * alerts whose level calls for it. An email that can't be sent is tried again at the next check.
	 */
	public Mono<Void> check() {
		return Mono.defer(() -> {
			Instant now = clock.instant();
			Mono<List<AlertProblem>> problems = Flux.fromIterable(rules)
					.concatMap(rule -> rule.problemsAt(now))
					.collectList();
			return Mono.zip(problems, alerts.findUnclosed().collectList())
					.flatMap(found -> raiseAndClose(found.getT1(), found.getT2(), now))
					.then(emailAdmins(now));
		});
	}

	/**
	 * Open and acknowledged alerts, red before yellow and newest first within a level, then the latest closed ones,
	 * last closed first.
	 */
	public Flux<Alert> shown() {
		// The sort is stable, so each level keeps the repository's newest-first order.
		return alerts.findUnclosed()
				.sort(Comparator.comparing(alert -> alert.kind().level()))
				.concatWith(alerts.findLatestClosed(settings.shownClosed()));
	}

	/**
	 * Marks an open alert acknowledged by the signed-in member; an alert already acknowledged stays as it was. Fails
	 * with {@link AlertNotFoundException} for an unknown id and {@link AlertClosedException} for a closed alert.
	 */
	public Mono<Alert> acknowledge(long id, String signedInEmail) {
		return alerts.findById(id)
				.switchIfEmpty(Mono.error(() -> new AlertNotFoundException(id)))
				.flatMap(alert -> switch (alert.state()) {
					case OPEN -> accounts.findSignedIn(signedInEmail)
							.flatMap(member -> alerts.acknowledge(id, member.id(), clock.instant()))
							.then(alerts.findById(id));
					case ACKNOWLEDGED -> Mono.just(alert);
					case CLOSED -> Mono.error(new AlertClosedException(id));
				})
				.filter(alert -> alert.acknowledgedAt() != null)
				.switchIfEmpty(Mono.error(() -> new AlertClosedException(id)));
	}

	private Mono<Void> raiseAndClose(List<AlertProblem> problems, List<Alert> unclosed, Instant now) {
		Set<ProblemKey> raised = unclosed.stream().map(ProblemKey::of).collect(Collectors.toSet());
		Set<ProblemKey> found = problems.stream().map(ProblemKey::of).collect(Collectors.toSet());
		Set<AlertKind> checkedKinds = rules.stream()
				.map(AlertRule::kinds)
				.flatMap(Collection::stream)
				.collect(Collectors.toSet());
		Flux<Void> raises = Flux.fromIterable(problems)
				.filter(problem -> !raised.contains(ProblemKey.of(problem)))
				.concatMap(problem -> alerts.raise(problem, now));
		Flux<Void> closes = Flux.fromIterable(unclosed)
				.filter(alert -> checkedKinds.contains(alert.kind()) && !found.contains(ProblemKey.of(alert)))
				.concatMap(alert -> alerts.close(alert.id(), now));
		return raises.thenMany(closes).then();
	}

	private Mono<Void> emailAdmins(Instant now) {
		List<AlertKind> emailedKinds = Arrays.stream(AlertKind.values())
				.filter(kind -> kind.level().emailsAdmins())
				.toList();
		return alerts.findAwaitingEmail(emailedKinds)
				.concatMap(alert -> alerts.claimEmail(alert.id(), now)
						.filter(Boolean::booleanValue)
						.flatMap(claimed -> emailAdmins(alert)))
				.then();
	}

	private Mono<Void> emailAdmins(Alert alert) {
		String level = alert.kind().level().name().toLowerCase(Locale.ROOT);
		String subject = "Social Media Harvester " + level + " alert: " + alert.kind().title();
		return accounts.adminEmails().collectList()
				.filter(admins -> !admins.isEmpty())
				.flatMap(admins -> mail.send(admins, subject,
						alert.message() + "\n\nRaised at " + alert.raisedAt() + ". See the Alerts page."))
				.onErrorResume(failure -> {
					log.warn("Could not email the Admins about alert {}, trying again at the next check: {}",
							alert.id(), failure.getMessage());
					return alerts.releaseEmail(alert.id());
				});
	}

	private record ProblemKey(AlertKind kind, String subject) {

		static ProblemKey of(AlertProblem problem) {
			return new ProblemKey(problem.kind(), problem.subject());
		}

		static ProblemKey of(Alert alert) {
			return new ProblemKey(alert.kind(), alert.subject());
		}
	}
}
