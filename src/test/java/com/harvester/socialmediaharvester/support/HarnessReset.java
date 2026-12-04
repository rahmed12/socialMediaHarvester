package com.harvester.socialmediaharvester.support;

import org.springframework.context.ApplicationContext;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestContext;
import org.springframework.test.context.TestExecutionListener;

import com.harvester.socialmediaharvester.config.FirstAdminProperties;
import com.harvester.socialmediaharvester.model.Role;

/**
 * Puts every {@link AppTest} back to the same state before each test method: the test clock at
 * {@link TestClock#START}, an empty {@link PlatformApiStub}, and every table except Flyway's history
 * empty apart from the first Admin, ids starting again from the first ({@link DatabaseReset}). Runs on the JUnit
 * thread, so blocking here is fine.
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
		context.getBean(RecordingMailSender.class).reset();
		resetDatabase(context);
	}

	private static void resetDatabase(ApplicationContext context) {
		FirstAdminProperties firstAdmin = context.getBean(FirstAdminProperties.class);
		String passwordHash = firstAdminPasswordHash(context.getBean(PasswordEncoder.class), firstAdmin.password());

		context.getBean(DatabaseReset.class).emptyEveryTable()
				.then(context.getBean(UserAccountRows.class)
						.insert(firstAdmin.email(), passwordHash, Role.ADMIN, TestClock.START))
				.block();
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
