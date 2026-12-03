package com.harvester.socialmediaharvester.repository;

import java.util.Collection;
import java.util.Optional;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;

import com.harvester.socialmediaharvester.model.RunCost;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * What Completed Collection Runs cost, for expected costs. Partial and Failed runs are left out: they stopped before
 * reading their whole Tracking Window.
 */
@Repository
public class RunCostRepository {

	private final DatabaseClient database;

	public RunCostRepository(DatabaseClient database) {
		this.database = database;
	}

	/** The latest Completed run of each of these Handles that has one. */
	public Flux<RunCost> latestCompleted(Collection<Long> handleIds) {
		if (handleIds.isEmpty()) {
			return Flux.empty();
		}
		return database.sql("""
				SELECT DISTINCT ON (handle_id) handle_id, cost, tracking_window_days
				FROM collection_run
				WHERE handle_id = ANY(:handles) AND status = 'COMPLETED' AND cost IS NOT NULL
				  AND kind <> 'RETENTION_REFRESH'
				ORDER BY handle_id, ended_at DESC, id DESC
				""")
				.bind("handles", handleIds.toArray(Long[]::new))
				.map(row -> new RunCost(row.get("handle_id", Long.class), row.get("cost", Integer.class),
						row.get("tracking_window_days", Integer.class)))
				.all();
	}

	/** The average cost per day of Tracking Window of the Platform's Completed runs; empty when it has none. */
	public Mono<Double> averageCostPerDay(String platformKey) {
		return database.sql("""
				SELECT avg(CAST(r.cost AS DOUBLE PRECISION) / r.tracking_window_days) AS per_day
				FROM collection_run r JOIN handle h ON h.id = r.handle_id
				WHERE h.platform_key = :platform AND r.status = 'COMPLETED' AND r.cost IS NOT NULL
				  AND r.kind <> 'RETENTION_REFRESH'
				""")
				.bind("platform", platformKey)
				.map(row -> Optional.ofNullable(row.get("per_day", Double.class)))
				.one()
				.flatMap(Mono::justOrEmpty);
	}
}
