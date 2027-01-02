package com.harvester.socialmediaharvester.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.RandomTestRunSchemaName;
import com.harvester.socialmediaharvester.support.TestSchema;

/** Upgrading removes what was stored of the Rate Limit Facebook and Instagram shared, "meta" (V26, ADR 0022). */
@AppTest
class SeparateMetaRateLimitsTest {

	/** The last migration while Facebook and Instagram shared one Rate Limit. */
	private static final String BEFORE_SEPARATE_RATE_LIMITS = "25";

	@Autowired
	Flyway flyway;

	private TestSchema upgraded;

	@BeforeEach
	void openASchemaFromBeforeSeparateRateLimits() {
		upgraded = TestSchema.open(dataSource(), RandomTestRunSchemaName.next(), Instant.now());
		flywayFor(BEFORE_SEPARATE_RATE_LIMITS).migrate();
	}

	@AfterEach
	void dropIt() {
		upgraded.close();
	}

	@Test
	void theSharedRateLimitsPauseGoesAndOtherRateLimitsStay() throws SQLException {
		insertPaused("meta");
		insertPaused("some-other-platform");

		flywayFor(null).migrate();

		assertThat(rateLimitNames()).containsExactly("some-other-platform");
	}

	private void insertPaused(String rateLimit) throws SQLException {
		try (Connection connection = dataSource().getConnection();
				PreparedStatement insert = connection.prepareStatement(
						"INSERT INTO " + table() + " (rate_limit, paused_until) VALUES (?, ?)")) {
			insert.setString(1, rateLimit);
			insert.setTimestamp(2, Timestamp.from(Instant.parse("2026-01-01T01:00:00Z")));
			insert.executeUpdate();
		}
	}

	private List<String> rateLimitNames() throws SQLException {
		List<String> names = new ArrayList<>();
		try (Connection connection = dataSource().getConnection();
				PreparedStatement select = connection.prepareStatement(
						"SELECT rate_limit FROM " + table() + " ORDER BY rate_limit");
				ResultSet result = select.executeQuery()) {
			while (result.next()) {
				names.add(result.getString("rate_limit"));
			}
		}
		return names;
	}

	private String table() {
		return '"' + upgraded.name().value() + "\".reported_rate_limit";
	}

	private DataSource dataSource() {
		return flyway.getConfiguration().getDataSource();
	}

	/** This schema's Flyway, migrating up to {@code target}, or to the latest migration when it is null. */
	private Flyway flywayFor(String target) {
		FluentConfiguration configuration = Flyway.configure().dataSource(dataSource())
				.schemas(upgraded.name().value());
		if (target != null) {
			configuration.target(target);
		}
		return configuration.load();
	}
}
