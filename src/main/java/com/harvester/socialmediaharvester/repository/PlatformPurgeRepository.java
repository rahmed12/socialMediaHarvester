package com.harvester.socialmediaharvester.repository;

import java.time.Instant;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;

import com.harvester.socialmediaharvester.model.PlatformPurge;

import io.r2dbc.spi.Readable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Whole-Platform purges: requested by an Admin, completed by a daily purge. At most one waits per Platform. */
@Repository
public class PlatformPurgeRepository {

	private static final String COLUMNS = "id, platform_key, requested_at, purge_run_id, completed_at";
	private static final String INSERT_WAITING_PURGE = """
			INSERT INTO platform_purge (platform_key, requested_at) VALUES (:platform, :requestedAt)
			ON CONFLICT (platform_key) WHERE completed_at IS NULL DO NOTHING
			RETURNING %s
			""".formatted(COLUMNS);

	private final DatabaseClient database;

	public PlatformPurgeRepository(DatabaseClient database) {
		this.database = database;
	}

	/** Records the request, or emits the one already waiting for the Platform. */
	public Mono<PlatformPurge> request(String platformKey, Instant requestedAt) {
		Mono<PlatformPurge> inserted = database.sql(INSERT_WAITING_PURGE)
				.bind("platform", platformKey)
				.bind("requestedAt", requestedAt)
				.map(PlatformPurgeRepository::platformPurge)
				.one();
		Mono<PlatformPurge> waiting = database.sql("SELECT " + COLUMNS
				+ " FROM platform_purge WHERE platform_key = :platform AND completed_at IS NULL")
				.bind("platform", platformKey)
				.map(PlatformPurgeRepository::platformPurge)
				.one();
		return inserted.switchIfEmpty(waiting);
	}

	/** The purges pending: waiting for the next daily purge, oldest request first. */
	public Flux<PlatformPurge> findPending() {
		return database.sql("SELECT " + COLUMNS
				+ " FROM platform_purge WHERE completed_at IS NULL ORDER BY requested_at, id")
				.map(PlatformPurgeRepository::platformPurge)
				.all();
	}

	/** Records that the daily purge finished deleting for this request. */
	public Mono<Void> complete(long id, long purgeRunId, Instant completedAt) {
		return database.sql("""
				UPDATE platform_purge SET purge_run_id = :purgeRun, completed_at = :completedAt WHERE id = :id
				""")
				.bind("id", id)
				.bind("purgeRun", purgeRunId)
				.bind("completedAt", completedAt)
				.then();
	}

	private static PlatformPurge platformPurge(Readable row) {
		return new PlatformPurge(row.get("id", Long.class), row.get("platform_key", String.class),
				row.get("requested_at", Instant.class), row.get("purge_run_id", Long.class),
				row.get("completed_at", Instant.class));
	}
}
