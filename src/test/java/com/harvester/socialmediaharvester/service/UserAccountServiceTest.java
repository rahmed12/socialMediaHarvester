package com.harvester.socialmediaharvester.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.harvester.socialmediaharvester.exception.EmailAlreadyInUseException;
import com.harvester.socialmediaharvester.exception.UsernameAlreadyInUseException;
import com.harvester.socialmediaharvester.model.Role;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.TestClock;

import reactor.test.StepVerifier;

/** Account creation and the email and username rules, against the real test database. */
@AppTest
class UserAccountServiceTest {

	@Autowired
	UserAccountService accounts;

	@Autowired
	TestClock clock;

	@Autowired
	PasswordEncoder passwordEncoder;

	@Test
	void anEmailDifferingOnlyInCaseIsAlreadyInUse() {
		StepVerifier.create(accounts.create("Viewer.One@Harvester.test", "viewer.one", "viewer-password", Role.VIEWER)
				.then(accounts.create("viewer.one@harvester.TEST", "someone.else", "another-password", Role.OPERATOR)))
				.expectError(EmailAlreadyInUseException.class)
				.verify();
	}

	@Test
	void aUsernameDifferingOnlyInCaseIsAlreadyInUse() {
		StepVerifier.create(accounts.create("sam@harvester.test", "Sam", "viewer-password", Role.VIEWER)
				.then(accounts.create("another.sam@harvester.test", "sAM", "another-password", Role.VIEWER)))
				.expectErrorSatisfies(error -> assertThat(error)
						.isInstanceOfSatisfying(UsernameAlreadyInUseException.class,
								taken -> assertThat(taken.username()).isEqualTo("sAM")))
				.verify();
	}

	@Test
	void anEmailAndAUsernameBothTakenIsTheEmailAlreadyInUse() {
		StepVerifier.create(accounts.create("both@harvester.test", "Both", "viewer-password", Role.VIEWER)
				.then(accounts.create(" BOTH@harvester.test ", "bOTH", "another-password", Role.VIEWER)))
				.expectError(EmailAlreadyInUseException.class)
				.verify();
	}

	@Test
	void renamingToAnotherAccountsUsernameInAnyCapitalsIsAlreadyInUse() {
		StepVerifier.create(accounts.create("first.rename@harvester.test", "Taken.Name", "viewer-password", Role.VIEWER)
				.then(accounts.create("second.rename@harvester.test", "free.name", "another-password", Role.VIEWER))
				.flatMap(second -> accounts.rename(second.id(), "taken.NAME")))
				.expectErrorSatisfies(error -> assertThat(error)
						.isInstanceOfSatisfying(UsernameAlreadyInUseException.class,
								taken -> assertThat(taken.username()).isEqualTo("taken.NAME")))
				.verify();
	}

	@Test
	void aNewAccountKeepsItsTypedEmailAndUsernameTheClockTimeAndAHashOfItsPassword() {
		Instant created = Instant.parse("2026-03-04T05:06:07Z");
		clock.setInstant(created);

		StepVerifier.create(accounts.create("  Operator.Two@Harvester.test ", "Operator_Two", "operator-password",
				Role.OPERATOR))
				.assertNext(account -> {
					assertThat(account.id()).isNotNull();
					assertThat(account.email()).isEqualTo("Operator.Two@Harvester.test");
					assertThat(account.username()).isEqualTo("Operator_Two");
					assertThat(account.role()).isEqualTo(Role.OPERATOR);
					assertThat(account.createdAt()).isEqualTo(created);
					assertThat(account.passwordHash()).doesNotContain("operator-password");
					assertThat(passwordEncoder.matches("operator-password", account.passwordHash())).isTrue();
				})
				.verifyComplete();

		StepVerifier.create(accounts.findByEmail("operator.two@harvester.test"))
				.assertNext(stored -> {
					assertThat(stored.email()).isEqualTo("Operator.Two@Harvester.test");
					assertThat(stored.createdAt()).isEqualTo(created);
					assertThat(passwordEncoder.matches("operator-password", stored.passwordHash())).isTrue();
				})
				.verifyComplete();
	}

	@Test
	void lookupTrimsTheEmailAndIgnoresCase() {
		StepVerifier.create(accounts.create("Viewer.Three@Harvester.test", "viewer.three", "viewer-password",
				Role.VIEWER)
				.then(accounts.findByEmail("  VIEWER.three@harvester.test  ")))
				.assertNext(account -> assertThat(account.email()).isEqualTo("Viewer.Three@Harvester.test"))
				.verifyComplete();
	}

	@Test
	void theFirstAdminMeansThereIsAnAccount() {
		StepVerifier.create(accounts.hasAnyAccount()).expectNext(true).verifyComplete();
	}
}
