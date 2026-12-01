package com.harvester.socialmediaharvester.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.harvester.socialmediaharvester.exception.EmailAlreadyInUseException;
import com.harvester.socialmediaharvester.model.Role;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.TestClock;

import reactor.test.StepVerifier;

/** Account creation and the email rules, against the real test database. */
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
		StepVerifier.create(accounts.create("Viewer.One@Harvester.test", "viewer-password", Role.VIEWER)
				.then(accounts.create("viewer.one@harvester.TEST", "another-password", Role.OPERATOR)))
				.expectError(EmailAlreadyInUseException.class)
				.verify();
	}

	@Test
	void aNewAccountKeepsItsTypedEmailTheClockTimeAndAHashOfItsPassword() {
		Instant created = Instant.parse("2026-03-04T05:06:07Z");
		clock.setInstant(created);

		StepVerifier.create(accounts.create("  Operator.Two@Harvester.test ", "operator-password", Role.OPERATOR))
				.assertNext(account -> {
					assertThat(account.id()).isNotNull();
					assertThat(account.email()).isEqualTo("Operator.Two@Harvester.test");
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
		StepVerifier.create(accounts.create("Viewer.Three@Harvester.test", "viewer-password", Role.VIEWER)
				.then(accounts.findByEmail("  VIEWER.three@harvester.test  ")))
				.assertNext(account -> assertThat(account.email()).isEqualTo("Viewer.Three@Harvester.test"))
				.verifyComplete();
	}

	@Test
	void theFirstAdminMeansThereIsAnAccount() {
		StepVerifier.create(accounts.hasAnyAccount()).expectNext(true).verifyComplete();
	}
}
