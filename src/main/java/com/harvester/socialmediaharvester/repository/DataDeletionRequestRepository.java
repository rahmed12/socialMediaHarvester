package com.harvester.socialmediaharvester.repository;

import java.time.Instant;
import java.util.List;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;

import com.harvester.socialmediaharvester.model.DataDeletionRequest;

import io.r2dbc.spi.Readable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Meta Data Deletion Requests: recorded when Meta asks, completed by a daily purge. */
@Repository
public class DataDeletionRequestRepository {

	private static final String COLUMNS = "id, confirmation_code, platform_keys, requested_at, purge_run_id, "
			+ "completed_at";
	private static final String RECORD_REQUEST = """
			WITH request AS (
			    INSERT INTO data_deletion_request (confirmation_code, platform_keys, requested_at)
			    VALUES (:code, :platforms, :requestedAt)
			    RETURNING %s
			), covered AS (
			    INSERT INTO data_deletion_request_authorization (data_deletion_request_id, authorization_id)
			    SELECT request.id, a.id
			    FROM request, handle_authorization a JOIN handle h ON h.id = a.handle_id
			    WHERE a.granted_by_user_id = :user AND h.platform_key = ANY(:platforms)
			)
			SELECT * FROM request
			""".formatted(COLUMNS);

	private final DatabaseClient database;

	public DataDeletionRequestRepository(DatabaseClient database) {
		this.database = database;
	}

	/**
	 * Records the request together with the Authorizations it covers: every one, whatever its state, that this
	 * Platform user granted on the request's Platforms' Handles. One statement, so it is recorded whole or not at all.
	 */
	public Mono<DataDeletionRequest> record(String confirmationCode, List<String> platformKeys,
			String platformUserId, Instant requestedAt) {
		return database.sql(RECORD_REQUEST)
				.bind("code", confirmationCode)
				.bind("platforms", platformKeys.toArray(String[]::new))
				.bind("requestedAt", requestedAt)
				.bind("user", platformUserId)
				.map(DataDeletionRequestRepository::request)
				.one();
	}

	public Mono<DataDeletionRequest> findByConfirmationCode(String confirmationCode) {
		return database.sql("SELECT " + COLUMNS + " FROM data_deletion_request WHERE confirmation_code = :code")
				.bind("code", confirmationCode)
				.map(DataDeletionRequestRepository::request)
				.one();
	}

	/** The requests waiting for the next daily purge, oldest first. */
	public Flux<DataDeletionRequest> findPending() {
		return database.sql("SELECT " + COLUMNS
				+ " FROM data_deletion_request WHERE completed_at IS NULL ORDER BY requested_at, id")
				.map(DataDeletionRequestRepository::request)
				.all();
	}

	/** Records that the daily purge finished deleting for this request. */
	public Mono<Void> complete(long id, long purgeRunId, Instant completedAt) {
		return database.sql("""
				UPDATE data_deletion_request SET purge_run_id = :purgeRun, completed_at = :completedAt WHERE id = :id
				""")
				.bind("id", id)
				.bind("purgeRun", purgeRunId)
				.bind("completedAt", completedAt)
				.then();
	}

	private static DataDeletionRequest request(Readable row) {
		String[] platformKeys = row.get("platform_keys", String[].class);
		return new DataDeletionRequest(row.get("id", Long.class), row.get("confirmation_code", String.class),
				platformKeys == null ? List.of() : List.of(platformKeys), row.get("requested_at", Instant.class),
				row.get("purge_run_id", Long.class), row.get("completed_at", Instant.class));
	}
}
