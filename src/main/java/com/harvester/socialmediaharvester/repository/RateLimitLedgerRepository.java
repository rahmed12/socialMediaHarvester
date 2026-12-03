package com.harvester.socialmediaharvester.repository;

import java.time.LocalDate;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;

import reactor.core.publisher.Mono;

/**
 * The Rate Limit ledger: units used per Platform, quota bucket and day. A charge is one statement, so two runs
 * charging at once can't both slip under the limit.
 */
@Repository
public class RateLimitLedgerRepository {

	/** Writes nothing, and returns no row, when the charge would take the day past {@code :limit}. */
	private static final String CHARGE = """
			INSERT INTO rate_limit_ledger (platform_key, bucket, ledger_day, units_used)
			SELECT :platform, :bucket, :day, :units WHERE :units <= :limit
			ON CONFLICT (platform_key, bucket, ledger_day)
			DO UPDATE SET units_used = rate_limit_ledger.units_used + EXCLUDED.units_used
			WHERE rate_limit_ledger.units_used + EXCLUDED.units_used <= :limit
			RETURNING units_used
			""";

	private final DatabaseClient database;

	public RateLimitLedgerRepository(DatabaseClient database) {
		this.database = database;
	}

	/** Adds {@code units} to the day unless that takes it past {@code limit}; emits whether it was added. */
	public Mono<Boolean> charge(String platformKey, String bucket, LocalDate day, int units, int limit) {
		return database.sql(CHARGE)
				.bind("platform", platformKey)
				.bind("bucket", bucket)
				.bind("day", day)
				.bind("units", units)
				.bind("limit", limit)
				.map(row -> row.get("units_used", Integer.class))
				.one()
				.hasElement();
	}

	/** The units the day has used so far, 0 before its first charge. */
	public Mono<Integer> used(String platformKey, String bucket, LocalDate day) {
		return database.sql("""
				SELECT units_used FROM rate_limit_ledger
				WHERE platform_key = :platform AND bucket = :bucket AND ledger_day = :day
				""")
				.bind("platform", platformKey)
				.bind("bucket", bucket)
				.bind("day", day)
				.map(row -> row.get("units_used", Integer.class))
				.one()
				.defaultIfEmpty(0);
	}
}
