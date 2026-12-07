package com.harvester.socialmediaharvester.repository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Optional;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;

import com.harvester.socialmediaharvester.model.ChartDay;
import com.harvester.socialmediaharvester.model.ChartSource;
import com.harvester.socialmediaharvester.model.HandleChartDay;
import com.harvester.socialmediaharvester.model.MetricSources;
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
	 * Each Handle's chart days from {@code from} to {@code to}, by Handle and day; a day before any snapshot has no
	 * row. Per Post and metric, the Private value when its latest Private snapshot gives it, otherwise the Public
	 * one, never both; then summed over the Handle's Posts.
	 */
	public Flux<HandleChartDay> dailyTotals(Collection<Long> handleIds, LocalDate from, LocalDate to) {
		return database.sql("""
				SELECT p.handle_id, d.day,
				       CAST(sum(COALESCE(pr.views, pu.views)) AS bigint) AS views,
				       count(pr.views) AS views_private,
				       count(pu.views) FILTER (WHERE pr.views IS NULL) AS views_public,
				       CAST(sum(COALESCE(pr.likes, pu.likes)) AS bigint) AS likes,
				       count(pr.likes) AS likes_private,
				       count(pu.likes) FILTER (WHERE pr.likes IS NULL) AS likes_public,
				       CAST(sum(COALESCE(pr.comments, pu.comments)) AS bigint) AS comments,
				       count(pr.comments) AS comments_private,
				       count(pu.comments) FILTER (WHERE pr.comments IS NULL) AS comments_public,
				       CAST(sum(COALESCE(pr.shares, pu.shares)) AS bigint) AS shares,
				       count(pr.shares) AS shares_private,
				       count(pu.shares) FILTER (WHERE pr.shares IS NULL) AS shares_public,
				       CAST(sum(COALESCE(pr.saves, pu.saves)) AS bigint) AS saves,
				       count(pr.saves) AS saves_private,
				       count(pu.saves) FILTER (WHERE pr.saves IS NULL) AS saves_public,
				       CAST(sum(COALESCE(pr.reach, pu.reach)) AS bigint) AS reach,
				       count(pr.reach) AS reach_private,
				       count(pu.reach) FILTER (WHERE pr.reach IS NULL) AS reach_public,
				       sum(COALESCE(pr.watch_time_seconds, pu.watch_time_seconds)) AS watch_time_seconds,
				       count(pr.watch_time_seconds) AS watch_time_seconds_private,
				       count(pu.watch_time_seconds) FILTER (WHERE pr.watch_time_seconds IS NULL)
				           AS watch_time_seconds_public
				FROM (SELECT CAST(g AS date) AS day
				      FROM generate_series(CAST(:from AS date), CAST(:to AS date), interval '1 day') g) d
				JOIN post p ON p.handle_id IN (:handles)
				LEFT JOIN LATERAL (
				    SELECT m.* FROM metric_snapshot m
				    WHERE m.post_id = p.id AND m.label = 'PUBLIC'
				      AND m.observed_at < (CAST(d.day + 1 AS timestamp) AT TIME ZONE 'UTC')
				    ORDER BY m.observed_at DESC, m.id DESC LIMIT 1
				) pu ON true
				LEFT JOIN LATERAL (
				    SELECT m.* FROM metric_snapshot m
				    WHERE m.post_id = p.id AND m.label = 'PRIVATE'
				      AND m.observed_at < (CAST(d.day + 1 AS timestamp) AT TIME ZONE 'UTC')
				    ORDER BY m.observed_at DESC, m.id DESC LIMIT 1
				) pr ON true
				WHERE pu.id IS NOT NULL OR pr.id IS NOT NULL
				GROUP BY p.handle_id, d.day
				ORDER BY p.handle_id, d.day
				""")
				.bind("handles", handleIds)
				.bind("from", from)
				.bind("to", to)
				.map(ChartRepository::chartDay)
				.all();
	}

	private static HandleChartDay chartDay(Readable row) {
		MetricTotals totals = new MetricTotals(row.get("views", Long.class), row.get("likes", Long.class),
				row.get("comments", Long.class), row.get("shares", Long.class), row.get("saves", Long.class),
				row.get("reach", Long.class), row.get("watch_time_seconds", BigDecimal.class));
		MetricSources sources = new MetricSources(source(row, "views"), source(row, "likes"),
				source(row, "comments"), source(row, "shares"), source(row, "saves"), source(row, "reach"),
				source(row, "watch_time_seconds"));
		return new HandleChartDay(row.get("handle_id", Long.class),
				new ChartDay(row.get("day", LocalDate.class), totals, sources));
	}

	private static ChartSource source(Readable row, String metric) {
		return ChartSource.of(row.get(metric + "_private", Long.class), row.get(metric + "_public", Long.class));
	}
}
