package com.harvester.socialmediaharvester.support;

import java.util.List;

import org.flywaydb.core.Flyway;
import org.springframework.context.ApplicationContext;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestContext;
import org.springframework.test.context.TestExecutionListener;

import com.harvester.socialmediaharvester.config.FirstAdminProperties;
import com.harvester.socialmediaharvester.model.Role;

import reactor.core.publisher.Mono;

/**
 * Puts every {@link AppTest} back to the same state before each test method: the test clock at
 * {@link TestClock#START}, an empty {@link PlatformApiStub}, and every table except Flyway's history
 * empty apart from the first Admin. Runs on the JUnit thread, so blocking here is fine.
 */
public class HarnessReset implements TestExecutionListener {

	/** Hashing is slow on purpose, so the first Admin's password is hashed once per password per test run. */
	private static PasswordHash firstAdminPasswordHash;

	private record PasswordHash(String password, String hash) {

		@Override
		public String toString() {
			return "PasswordHash[password=****, hash=****]";
		}
	}

	@Override
	public void beforeTestMethod(TestContext testContext) {
		ApplicationContext context = testContext.getApplicationContext();
		context.getBean(TestClock.class).setInstant(TestClock.START);
		context.getBean(PlatformApiStub.class).reset();
		resetDatabase(context);
	}

	private static void resetDatabase(ApplicationContext context) {
		DatabaseClient database = context.getBean(DatabaseClient.class);
		String flywayHistory = context.getBean(Flyway.class).getConfiguration().getTable();
		FirstAdminProperties firstAdmin = context.getBean(FirstAdminProperties.class);
		String passwordHash = firstAdminPasswordHash(context.getBean(PasswordEncoder.class), firstAdmin.password());

		database.sql("SELECT tablename FROM pg_tables WHERE schemaname = current_schema() AND tablename <> :history")
				.bind("history", flywayHistory)
				.map(row -> row.get("tablename", String.class))
				.all()
				.collectList()
				.flatMap(tables -> truncate(database, tables))
				.then(database.sql("INSERT INTO user_account (email, password_hash, role, created_at) "
						+ "VALUES (:email, :passwordHash, :role, :createdAt)")
						.bind("email", firstAdmin.email())
						.bind("passwordHash", passwordHash)
						.bind("role", Role.ADMIN.name())
						.bind("createdAt", TestClock.START)
						.then())
				.block();
	}

	private static Mono<Void> truncate(DatabaseClient database, List<String> tables) {
		if (tables.isEmpty()) {
			return Mono.empty();
		}
		List<String> quoted = tables.stream().map(table -> '"' + table.replace("\"", "\"\"") + '"').toList();
		return database.sql("TRUNCATE " + String.join(", ", quoted) + " RESTART IDENTITY CASCADE").then();
	}

	/**
	 * App tests usually share the test profile's first-Admin settings, so one hash serves the whole run. A
	 * context with another password gets a hash of its own.
	 */
	static synchronized String firstAdminPasswordHash(PasswordEncoder encoder, String password) {
		if (firstAdminPasswordHash == null || !firstAdminPasswordHash.password().equals(password)) {
			firstAdminPasswordHash = new PasswordHash(password, encoder.encode(password));
		}
		return firstAdminPasswordHash.hash();
	}
}
