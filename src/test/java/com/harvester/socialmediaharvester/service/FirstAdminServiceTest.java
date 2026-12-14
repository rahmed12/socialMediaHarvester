package com.harvester.socialmediaharvester.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.r2dbc.core.DatabaseClient;

import com.harvester.socialmediaharvester.config.FirstAdminProperties;
import com.harvester.socialmediaharvester.model.Role;
import com.harvester.socialmediaharvester.model.Secret;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.TestClock;
import com.harvester.socialmediaharvester.support.UserAccountRows;

import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import reactor.test.StepVerifier;

/** The first Admin is created from config on an empty database only. */
@AppTest
class FirstAdminServiceTest {

	@Autowired
	FirstAdminProperties configured;

	@Autowired
	FirstAdminService firstAdmin;

	@Autowired
	UserAccountService accounts;

	@Autowired
	UserAccountRows rows;

	@Autowired
	DatabaseClient database;

	@Test
	void anExistingUserMeansNoSeedingAndNoUsernameIsNeeded() {
		FirstAdminProperties someoneElse = new FirstAdminProperties("someone.else@harvester.test", null,
				new Secret("someone-else-password"), configured.startupTimeoutMinutes());

		StepVerifier.create(seeder(someoneElse).seedIfEmpty()).verifyComplete();

		StepVerifier.create(accounts.findByEmail("someone.else@harvester.test")).verifyComplete();
		StepVerifier.create(countAccounts()).expectNext(1L).verifyComplete();
	}

	@Test
	void anEmptyDatabaseGetsTheConfiguredAdmin() {
		StepVerifier.create(emptyTheDatabase().then(firstAdmin.seedIfEmpty())).verifyComplete();

		StepVerifier.create(accounts.findByEmail(configured.email()))
				.assertNext(account -> {
					assertThat(account.email()).isEqualTo(configured.email());
					assertThat(account.username()).isEqualTo("first.admin");
					assertThat(account.role()).isEqualTo(Role.ADMIN);
					assertThat(account.createdAt()).isEqualTo(TestClock.START);
				})
				.verifyComplete();
	}

	@Test
	void twoInstancesSeedingAtOnceLeaveExactlyOneAdmin() {
		// Proves the outcome, not the race: the duplicate-email mapping is proven
		// deterministically in UserAccountServiceTest.
		Mono<Void> one = firstAdmin.seedIfEmpty().subscribeOn(Schedulers.parallel());
		Mono<Void> other = firstAdmin.seedIfEmpty().subscribeOn(Schedulers.parallel());

		StepVerifier.create(emptyTheDatabase().then(Mono.when(one, other))).verifyComplete();

		StepVerifier.create(countAccounts()).expectNext(1L).verifyComplete();
		StepVerifier.create(accounts.findByEmail(configured.email()))
				.assertNext(account -> assertThat(account.role()).isEqualTo(Role.ADMIN))
				.verifyComplete();
	}

	@Test
	void anEmptyDatabaseWithoutFirstAdminConfigIsReportedClearly() {
		FirstAdminProperties missing = new FirstAdminProperties(null, "first.admin", null,
				configured.startupTimeoutMinutes());

		StepVerifier.create(emptyTheDatabase().then(seeder(missing).seedIfEmpty()))
				.expectErrorSatisfies(error -> assertThat(error)
						.isInstanceOf(IllegalStateException.class)
						.hasMessage("The database has no user accounts, so the first Admin must be created, but "
								+ FirstAdminProperties.PREFIX + ".email or " + FirstAdminProperties.PREFIX
								+ ".password is missing. "
								+ "Set HARVESTER_FIRST_ADMIN_EMAIL and HARVESTER_FIRST_ADMIN_PASSWORD."))
				.verify();
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = { "first.admin@harvester.test", "first admin", "a-username-longer-than-thirty-chars" })
	void anEmptyDatabaseWithoutAValidFirstAdminUsernameIsReportedClearly(String username) {
		FirstAdminProperties badUsername = new FirstAdminProperties(configured.email(), username,
				configured.password(), configured.startupTimeoutMinutes());

		StepVerifier.create(emptyTheDatabase().then(seeder(badUsername).seedIfEmpty()))
				.expectErrorSatisfies(error -> assertThat(error)
						.isInstanceOf(IllegalStateException.class)
						.hasMessage("The database has no user accounts, so the first Admin must be created, but "
								+ FirstAdminProperties.PREFIX + ".username is missing or not a valid username "
								+ "(1 to 30 letters, digits, \".\", \"-\" or \"_\"). "
								+ "Set HARVESTER_FIRST_ADMIN_USERNAME."))
				.verify();
		StepVerifier.create(countAccounts()).expectNext(0L).verifyComplete();
	}

	private FirstAdminService seeder(FirstAdminProperties properties) {
		return new FirstAdminService(properties, accounts);
	}

	private Mono<Void> emptyTheDatabase() {
		return rows.deleteAll();
	}

	private Mono<Long> countAccounts() {
		return database.sql("SELECT count(*) AS accounts FROM user_account")
				.map(row -> row.get("accounts", Long.class))
				.one();
	}
}
