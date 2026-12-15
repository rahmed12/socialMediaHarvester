package com.harvester.socialmediaharvester.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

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

/**
 * Upgrading gives each account from before usernames a starting username from its email (V24): allowed characters
 * before "@", cut to 30, "user" if none are left, and the lowest number from 2 added when taken in any capitals.
 */
@AppTest
class StartingUsernamesTest {

	/** The last migration before user accounts had usernames. */
	private static final String BEFORE_USERNAMES = "23";

	@Autowired
	Flyway flyway;

	private TestSchema upgraded;

	@BeforeEach
	void openASchemaFromBeforeUsernames() {
		upgraded = TestSchema.open(dataSource(), RandomTestRunSchemaName.next(), Instant.now());
		flywayFor(BEFORE_USERNAMES).migrate();
	}

	@AfterEach
	void dropIt() {
		upgraded.close();
	}

	@Test
	void everyExistingAccountGetsAStartingUsername() throws SQLException {
		insertInOldShape("Sam@harvester.test");
		insertInOldShape("sam@elsewhere.test");
		insertInOldShape("SAM@third.test");
		insertInOldShape("o'brien+alerts@harvester.test");
		insertInOldShape("+++@harvester.test");
		insertInOldShape("!!!@elsewhere.test");
		insertInOldShape("a.very-long_name.that.goes.past.thirty.characters@harvester.test");
		insertInOldShape("a.very-long_name.that.goes.past.thirty.chars.too@harvester.test");

		flywayFor(null).migrate();

		assertThat(usernamesByEmail()).containsExactly(
				Map.entry("Sam@harvester.test", "Sam"),
				Map.entry("sam@elsewhere.test", "sam2"),
				Map.entry("SAM@third.test", "SAM3"),
				Map.entry("o'brien+alerts@harvester.test", "obrienalerts"),
				Map.entry("+++@harvester.test", "user"),
				Map.entry("!!!@elsewhere.test", "user2"),
				Map.entry("a.very-long_name.that.goes.past.thirty.characters@harvester.test",
						"a.very-long_name.that.goes.pas"),
				Map.entry("a.very-long_name.that.goes.past.thirty.chars.too@harvester.test",
						"a.very-long_name.that.goes.pa2"));
	}

	@Test
	void anEmptyUserAccountTableUpgradesToo() throws SQLException {
		flywayFor(null).migrate();

		assertThat(usernamesByEmail()).isEmpty();
	}

	private void insertInOldShape(String email) throws SQLException {
		try (Connection connection = dataSource().getConnection();
				PreparedStatement insert = connection.prepareStatement("INSERT INTO " + table()
						+ " (email, password_hash, role, created_at) VALUES (?, 'not-a-hash', 'VIEWER', ?)")) {
			insert.setString(1, email);
			insert.setTimestamp(2, Timestamp.from(Instant.parse("2026-01-01T00:00:00Z")));
			insert.executeUpdate();
		}
	}

	private Map<String, String> usernamesByEmail() throws SQLException {
		Map<String, String> usernames = new LinkedHashMap<>();
		try (Connection connection = dataSource().getConnection();
				PreparedStatement select = connection.prepareStatement(
						"SELECT email, username FROM " + table() + " ORDER BY id");
				ResultSet result = select.executeQuery()) {
			while (result.next()) {
				usernames.put(result.getString("email"), result.getString("username"));
			}
		}
		return usernames;
	}

	private String table() {
		return '"' + upgraded.name().value() + "\".user_account";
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
