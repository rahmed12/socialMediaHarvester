package com.harvester.socialmediaharvester.repository;

import java.time.Instant;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;

import com.harvester.socialmediaharvester.model.HandleRunState;
import com.harvester.socialmediaharvester.model.HandleStatus;

import reactor.core.publisher.Flux;

/** Each Handle's runs since its last Completed run, for the alert rules. */
@Repository
public class HandleRunStateRepository {

	private final DatabaseClient database;

	public HandleRunStateRepository(DatabaseClient database) {
		this.database = database;
	}

	/** Every Handle that isn't removed. */
	public Flux<HandleRunState> findNotRemoved() {
		return database.sql("""
				SELECT h.id, h.name, h.status, h.created_at, c.ended_at AS last_completed_at,
				       f.id AS failed_run_id, f.ended_at AS failed_at, p.id AS partial_run_id,
				       p.ended_at AS partial_ended_at
				FROM handle h
				LEFT JOIN LATERAL (SELECT r.ended_at FROM collection_run r
				                   WHERE r.handle_id = h.id AND r.status = 'COMPLETED' AND r.kind <> 'RETENTION_REFRESH'
				                   ORDER BY r.ended_at DESC LIMIT 1) c ON TRUE
				LEFT JOIN LATERAL (SELECT r.id, r.ended_at FROM collection_run r
				                   WHERE r.handle_id = h.id AND r.status = 'FAILED' AND r.kind <> 'RETENTION_REFRESH'
				                     AND (c.ended_at IS NULL OR r.ended_at > c.ended_at)
				                   ORDER BY r.ended_at DESC LIMIT 1) f ON TRUE
				LEFT JOIN LATERAL (SELECT r.id, r.ended_at FROM collection_run r
				                   WHERE r.handle_id = h.id AND r.status = 'PARTIAL' AND r.kind <> 'RETENTION_REFRESH'
				                     AND (c.ended_at IS NULL OR r.ended_at > c.ended_at)
				                   ORDER BY r.ended_at LIMIT 1) p ON TRUE
				WHERE h.status <> 'REMOVED'
				ORDER BY h.id
				""")
				.map(row -> new HandleRunState(row.get("id", Long.class), row.get("name", String.class),
						HandleStatus.valueOf(row.get("status", String.class)), row.get("created_at", Instant.class),
						row.get("last_completed_at", Instant.class), row.get("failed_run_id", Long.class),
						row.get("failed_at", Instant.class), row.get("partial_run_id", Long.class),
						row.get("partial_ended_at", Instant.class)))
				.all();
	}
}
