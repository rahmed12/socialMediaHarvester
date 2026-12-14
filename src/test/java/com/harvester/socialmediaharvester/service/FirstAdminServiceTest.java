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
	void anEmptyDatabaseWithoutFirstAdminConfigNamesEveryMissingSetting() {
		FirstAdminProperties missing = new FirstAdminProperties(null, null, null, configured.startupTimeoutMinutes());

		StepVerifier.create(emptyTheDatabase().then(seeder(missing).seedIfEmpty()))
				.expectErrorSatisfies(error -> assertThat(error)
						.isInstanceOf(IllegalStateException.class)
						.hasMessage("The database has no user accounts, so the first Admin must be created, but "
								+ "these settings are missing: "
								+ "HARVESTER_FIRST_ADMIN_EMAIL (" + FirstAdminProperties.PREFIX + ".email), "
								+ "HARVESTER_FIRST_ADMIN_USERNAME (" + FirstAdminProperties.PREFIX + ".username), "
								+ "HARVESTER_FIRST_ADMIN_PASSWORD (" + FirstAdminProperties.PREFIX + ".password)."))
				.verify();
		StepVerifier.create(countAccounts()).expectNext(0L).verifyComplete();
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = " ")
	void anEmptyDatabaseWithoutAFirstAdminUsernameNamesOnlyThatSetting(String username) {
		FirstAdminProperties noUsername = new FirstAdminProperties(configured.email(), username,
				configured.password(), configured.startupTimeoutMinutes());

		StepVerifier.create(emptyTheDatabase().then(seeder(noUsername).seedIfEmpty()))
				.expectErrorSatisfies(error -> assertThat(error)
						.isInstanceOf(IllegalStateException.class)
						.hasMessage("The database has no user accounts, so the first Admin must be created, but "
								+ "these settings are missing: "
								+ "HARVESTER_FIRST_ADMIN_USERNAME (" + FirstAdminProperties.PREFIX + ".username)."))
				.verify();
		StepVerifier.create(countAccounts()).expectNext(0L).verifyComplete();
	}

	@Test
	void anEmptyDatabaseWithoutAFirstAdminPasswordNamesOnlyThatSetting() {
		FirstAdminProperties noPassword = new FirstAdminProperties(configured.email(), configured.username(),
				new Secret(""), configured.startupTimeoutMinutes());

		StepVerifier.create(emptyTheDatabase().then(seeder(noPassword).seedIfEmpty()))
				.expectErrorSatisfies(error -> assertThat(error)
						.isInstanceOf(IllegalStateException.class)
						.hasMessage("The database has no user accounts, so the first Admin must be created, but "
								+ "these settings are missing: "
								+ "HARVESTER_FIRST_ADMIN_PASSWORD (" + FirstAdminProperties.PREFIX + ".password)."))
				.verify();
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
