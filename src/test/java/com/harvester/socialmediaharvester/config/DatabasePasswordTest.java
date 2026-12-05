package com.harvester.socialmediaharvester.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.context.TestPropertySource;

import com.harvester.socialmediaharvester.support.AppTest;

import reactor.test.StepVerifier;

/**
 * R2DBC and Flyway log in with the password held as a {@code Secret} in {@link DatabaseProperties}, not with
 * Spring's own {@code spring.r2dbc.password} / {@code spring.flyway.password}: wrong values there change nothing.
 */
@AppTest
@TestPropertySource(properties = {
		"spring.r2dbc.password=" + DatabasePasswordTest.WRONG_PASSWORD,
		"spring.flyway.password=" + DatabasePasswordTest.WRONG_PASSWORD })
class DatabasePasswordTest {

	static final String WRONG_PASSWORD = "not-the-database-password";

	@Autowired
	DatabaseClient databaseClient;

	@Autowired
	Flyway flyway;

	@Test
	void r2dbcLogsInWithTheSecret() {
		StepVerifier.create(databaseClient.sql("SELECT 1").map(row -> row.get(0, Integer.class)).one())
				.expectNext(1)
				.verifyComplete();
	}

	@Test
	void flywayLogsInWithTheSecret() {
		assertThat(flyway.info().current()).isNotNull();
	}
}
