package com.harvester.socialmediaharvester.repository;

import java.time.Instant;
import java.util.Collection;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;

import com.harvester.socialmediaharvester.model.Alert;
import com.harvester.socialmediaharvester.model.AlertKind;
import com.harvester.socialmediaharvester.model.AlertProblem;
import com.harvester.socialmediaharvester.model.AlertState;

import io.r2dbc.spi.Readable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Alerts with the name of their Handle and the username of whoever acknowledged them, mapped by hand. */
@Repository
public class AlertRepository {

	private static final String SELECT = """
			SELECT a.id, a.kind, a.subject, a.handle_id, h.name AS handle_name, a.message, a.state, a.raised_at,
			       a.acknowledged_at, u.username AS acknowledged_by, a.closed_at, a.emailed_at
			FROM alert a
			LEFT JOIN handle h ON h.id = a.handle_id
			LEFT JOIN user_account u ON u.id = a.acknowledged_by
			""";

	private final DatabaseClient database;

	public AlertRepository(DatabaseClient database) {
		this.database = database;
	}

	/** Open and acknowledged alerts, newest first. */
	public Flux<Alert> findUnclosed() {
		return database.sql(SELECT + " WHERE a.state <> 'CLOSED' ORDER BY a.raised_at DESC, a.id DESC")
				.map(AlertRepository::alert)
				.all();
	}

	/** The latest closed alerts, last closed first. */
	public Flux<Alert> findLatestClosed(int count) {
		return database.sql(SELECT + " WHERE a.state = 'CLOSED' ORDER BY a.closed_at DESC, a.id DESC LIMIT :count")
				.bind("count", count)
				.map(AlertRepository::alert)
				.all();
	}

	public Mono<Alert> findById(long id) {
		return database.sql(SELECT + " WHERE a.id = :id")
				.bind("id", id)
				.map(AlertRepository::alert)
				.one();
	}

	/**
	 * Opens an alert for the problem. Does nothing when the problem already has an alert that isn't closed, so two
	 * checks at once raise it once.
	 */
	public Mono<Void> raise(AlertProblem problem, Instant raisedAt) {
		DatabaseClient.GenericExecuteSpec statement = database.sql("""
				INSERT INTO alert (kind, subject, handle_id, message, state, raised_at)
				VALUES (:kind, :subject, :handle, :message, 'OPEN', :raisedAt)
				ON CONFLICT (kind, subject) WHERE state <> 'CLOSED' DO NOTHING
				""")
				.bind("kind", problem.kind().name())
				.bind("subject", problem.subject())
				.bind("message", problem.message())
				.bind("raisedAt", raisedAt);
		statement = problem.handleId() == null ? statement.bindNull("handle", Long.class)
				: statement.bind("handle", problem.handleId());
		return statement.then();
	}

	public Mono<Void> close(long id, Instant closedAt) {
		return database.sql("UPDATE alert SET state = 'CLOSED', closed_at = :closedAt WHERE id = :id "
				+ "AND state <> 'CLOSED'")
				.bind("id", id)
				.bind("closedAt", closedAt)
				.then();
	}

	/** Marks an open alert acknowledged; emits whether it was open. */
	public Mono<Boolean> acknowledge(long id, long userAccountId, Instant acknowledgedAt) {
		return database.sql("""
				UPDATE alert SET state = 'ACKNOWLEDGED', acknowledged_at = :at, acknowledged_by = :by
				WHERE id = :id AND state = 'OPEN'
				""")
				.bind("id", id)
				.bind("by", userAccountId)
				.bind("at", acknowledgedAt)
				.fetch().rowsUpdated()
				.map(rows -> rows > 0);
	}

	/** The subjects that ever had an alert of the kind, closed ones included. */
	public Flux<String> findSubjectsEverRaised(AlertKind kind) {
		return database.sql("SELECT DISTINCT subject FROM alert WHERE kind = :kind")
				.bind("kind", kind.name())
				.map(row -> row.get("subject", String.class))
				.all();
	}

	/** Alerts of these kinds that aren't closed and whose email hasn't gone out, oldest first. */
	public Flux<Alert> findAwaitingEmail(Collection<AlertKind> kinds) {
		if (kinds.isEmpty()) {
			return Flux.empty();
		}
		return database.sql(SELECT + """
				WHERE a.state <> 'CLOSED' AND a.emailed_at IS NULL AND a.kind = ANY(:kinds)
				ORDER BY a.raised_at, a.id
				""")
				.bind("kinds", kinds.stream().map(AlertKind::name).toArray(String[]::new))
				.map(AlertRepository::alert)
				.all();
	}

	/** Takes the alert's email on; emits whether this caller took it, so two app instances never both send it. */
	public Mono<Boolean> claimEmail(long id, Instant emailedAt) {
		return database.sql("UPDATE alert SET emailed_at = :at WHERE id = :id AND emailed_at IS NULL")
				.bind("id", id)
				.bind("at", emailedAt)
				.fetch().rowsUpdated()
				.map(rows -> rows > 0);
	}

	/** Gives a claimed email back after it could not be sent, so the next check tries again. */
	public Mono<Void> releaseEmail(long id) {
		return database.sql("UPDATE alert SET emailed_at = NULL WHERE id = :id")
				.bind("id", id)
				.then();
	}

	private static Alert alert(Readable row) {
		return new Alert(row.get("id", Long.class), AlertKind.valueOf(row.get("kind", String.class)),
				row.get("subject", String.class), row.get("handle_id", Long.class),
				row.get("handle_name", String.class), row.get("message", String.class),
				AlertState.valueOf(row.get("state", String.class)), row.get("raised_at", Instant.class),
				row.get("acknowledged_at", Instant.class), row.get("acknowledged_by", String.class),
				row.get("closed_at", Instant.class), row.get("emailed_at", Instant.class));
	}
}
