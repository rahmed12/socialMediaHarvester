package com.harvester.socialmediaharvester.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.r2dbc.core.DatabaseClient;

import com.harvester.socialmediaharvester.model.Brand;
import com.harvester.socialmediaharvester.model.Handle;
import com.harvester.socialmediaharvester.model.HandleStatus;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.TestClock;

import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

/**
 * The database itself refuses a QUEUED run nobody could claim, a Deletion Log entry whose confirmation code doesn't
 * match its reason, and a Data Deletion Request naming no Platform.
 */
@AppTest
class QueueAndDeletionConstraintsTest {

	private static final Instant NOW = TestClock.START;

	@Autowired
	DatabaseClient database;

	@Autowired
	BrandRepository brands;

	@Autowired
	HandleRepository handles;

	@Test
	void aQueuedRunNeedsADueTime() {
		long handle = newHandle();

		StepVerifier.create(insertRun(handle, "QUEUED", null))
				.expectErrorSatisfies(failure -> assertThat(failure).isInstanceOf(DataIntegrityViolationException.class)
						.hasMessageContaining("collection_run_due_if_queued"))
				.verify();
		StepVerifier.create(insertRun(handle, "QUEUED", NOW)).verifyComplete();
	}

	@Test
	void aDeletionLogEntryCarriesAConfirmationCodeExactlyForADataDeletionRequest() {
		String check = "deletion_log_confirmation_code_iff_data_deletion_request";

		StepVerifier.create(insertDeletion("DATA_DELETION_REQUEST", null))
				.expectErrorSatisfies(failure -> assertThat(failure).isInstanceOf(DataIntegrityViolationException.class)
						.hasMessageContaining(check))
				.verify();
		StepVerifier.create(insertDeletion("RAW_PAYLOAD_AGE", "code-1"))
				.expectErrorSatisfies(failure -> assertThat(failure).isInstanceOf(DataIntegrityViolationException.class)
						.hasMessageContaining(check))
				.verify();
		StepVerifier.create(insertDeletion("DATA_DELETION_REQUEST", "code-1")).verifyComplete();
		StepVerifier.create(insertDeletion("RAW_PAYLOAD_AGE", null)).verifyComplete();
	}

	@Test
	void aDataDeletionRequestNamesAtLeastOnePlatform() {
		StepVerifier.create(insertDeletionRequest("code-1", new String[0]))
				.expectErrorSatisfies(failure -> assertThat(failure).isInstanceOf(DataIntegrityViolationException.class)
						.hasMessageContaining("data_deletion_request_names_a_platform"))
				.verify();
		StepVerifier.create(insertDeletionRequest("code-2", new String[] {"facebook"})).verifyComplete();
	}

	private long newHandle() {
		long brand = brands.save(new Brand(null, "NBA", NOW, null)).block().id();
		return handles.save(new Handle(null, brand, "youtube", "channel-1", "@handle1", HandleStatus.ACTIVE, NOW,
				null)).block().id();
	}

	private Mono<Void> insertRun(long handleId, String status, Instant dueAt) {
		DatabaseClient.GenericExecuteSpec statement = database.sql("""
				INSERT INTO collection_run (handle_id, kind, status, tracking_window_days, due_at)
				VALUES (:handle, 'MANUAL', :status, 14, :due)
				""")
				.bind("handle", handleId)
				.bind("status", status);
		return (dueAt == null ? statement.bindNull("due", Instant.class) : statement.bind("due", dueAt)).then();
	}

	private Mono<Void> insertDeletion(String reason, String confirmationCode) {
		DatabaseClient.GenericExecuteSpec statement = database.sql("""
				INSERT INTO deletion_log (platform_key, scope, reason, requested_at, completed_at, raw_payloads, posts,
				                          metric_snapshots, handle_snapshots, confirmation_code)
				VALUES ('facebook', 'PLATFORM', :reason, :now, :now, 0, 0, 0, 0, :code)
				""")
				.bind("reason", reason)
				.bind("now", NOW);
		return (confirmationCode == null ? statement.bindNull("code", String.class)
				: statement.bind("code", confirmationCode)).then();
	}

	private Mono<Void> insertDeletionRequest(String confirmationCode, String[] platformKeys) {
		return database.sql("""
				INSERT INTO data_deletion_request (confirmation_code, platform_keys, requested_at)
				VALUES (:code, :platforms, :now)
				""")
				.bind("code", confirmationCode)
				.bind("platforms", platformKeys)
				.bind("now", NOW)
				.then();
	}
}
