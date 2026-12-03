package com.harvester.socialmediaharvester.repository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Optional;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;

import com.harvester.socialmediaharvester.model.DataLabel;
import com.harvester.socialmediaharvester.model.LabelledDailyTotals;
import com.harvester.socialmediaharvester.model.MetricTotals;

import io.r2dbc.spi.Readable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Per-day metric totals for charts, mapped by hand: Spring Data's projections read class files on first use, which
 * blocks the event loop. Days are UTC. Each day takes each Post's latest snapshot as of its end, however long ago
 * it was taken, so Frozen Posts carry their last value forward and no snapshot interval is assumed.
 */
@Repository
public class ChartRepository {

	private final DatabaseClient database;

	public ChartRepository(DatabaseClient database) {
		this.database = database;
	}

	/** The day of the earliest Metric Snapshot of any Post of these Handles; empty if they have none. */
	public Mono<LocalDate> firstObservedDay(Collection<Long> handleIds) {
		return database.sql("""
				SELECT CAST(min(s.observed_at AT TIME ZONE 'UTC') AS date) AS first_day
				FROM metric_snapshot s
				JOIN post p ON p.id = s.post_id
				WHERE p.handle_id IN (:handles)
				""")
				.bind("handles", handleIds)
				.map(row -> Optional.ofNullable(row.get("first_day", LocalDate.class)))
				.one()
				.flatMap(Mono::justOrEmpty);
	}

	/**
	 * Each Handle's totals per label for each day from {@code from} to {@code to}, by Handle, day and label. A day
	 * before any snapshot of a label has no row for it. Public and Private snapshots are summed apart, never
	 * together.
	 */
	public Flux<LabelledDailyTotals> dailyTotals(Collection<Long> handleIds, LocalDate from, LocalDate to) {
		return database.sql("""
				SELECT p.handle_id, d.day, s.label,
				       CAST(sum(s.views) AS bigint) AS views, CAST(sum(s.likes) AS bigint) AS likes,
				       CAST(sum(s.comments) AS bigint) AS comments, CAST(sum(s.shares) AS bigint) AS shares,
				       CAST(sum(s.saves) AS bigint) AS saves, CAST(sum(s.reach) AS bigint) AS reach,
				       sum(s.watch_time_seconds) AS watch_time_seconds
				FROM (SELECT CAST(g AS date) AS day
				      FROM generate_series(CAST(:from AS date), CAST(:to AS date), interval '1 day') g) d
				JOIN post p ON p.handle_id IN (:handles)
				JOIN LATERAL (
				    SELECT DISTINCT ON (m.label) m.*
				    FROM metric_snapshot m
				    WHERE m.post_id = p.id
				      AND m.observed_at < (CAST(d.day + 1 AS timestamp) AT TIME ZONE 'UTC')
				    ORDER BY m.label, m.observed_at DESC, m.id DESC
				) s ON true
				GROUP BY p.handle_id, d.day, s.label
				ORDER BY p.handle_id, d.day, s.label
				""")
				.bind("handles", handleIds)
				.bind("from", from)
				.bind("to", to)
				.map(ChartRepository::dailyTotals)
				.all();
	}

	private static LabelledDailyTotals dailyTotals(Readable row) {
		MetricTotals totals = new MetricTotals(row.get("views", Long.class), row.get("likes", Long.class),
				row.get("comments", Long.class), row.get("shares", Long.class), row.get("saves", Long.class),
				row.get("reach", Long.class), row.get("watch_time_seconds", BigDecimal.class));
		return new LabelledDailyTotals(row.get("handle_id", Long.class), row.get("day", LocalDate.class),
				DataLabel.valueOf(row.get("label", String.class)), totals);
	}
}
