package com.harvester.socialmediaharvester.repository;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.r2dbc.core.DatabaseClient;

import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.TestClock;

import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

/** The database itself refuses a Username that isn't 1 to 30 letters, digits, ".", "-" or "_" (GLOSSARY.md). */
@AppTest
class UsernameConstraintTest {

	private static final String CHECK = "user_account_username_format";

	@Autowired
	DatabaseClient database;

	@Test
	void anEmptyUsernameIsRefused() {
		assertRefused("", "empty@harvester.test");
	}

	@Test
	void aUsernameOverThirtyCharactersIsRefused() {
		assertRefused("a".repeat(31), "long@harvester.test");
	}

	@Test
	void aUsernameWithAnotherCharacterIsRefused() {
		assertRefused("sam smith", "space@harvester.test");
		assertRefused("sam@home", "at@harvester.test");
	}

	@Test
	void thirtyLettersDigitsDotsHyphensAndUnderscoresAreAllowed() {
		StepVerifier.create(insertAccount("Sam.O-Brien_2" + "x".repeat(17), "fine@harvester.test")).verifyComplete();
	}

	private void assertRefused(String username, String email) {
		StepVerifier.create(insertAccount(username, email))
				.expectErrorSatisfies(failure -> assertThat(failure).isInstanceOf(DataIntegrityViolationException.class)
						.hasMessageContaining(CHECK))
				.verify();
	}

	private Mono<Void> insertAccount(String username, String email) {
		return database.sql("""
				INSERT INTO user_account (email, username, password_hash, role, created_at)
				VALUES (:email, :username, 'hash', 'VIEWER', :now)
				""")
				.bind("email", email)
				.bind("username", username)
				.bind("now", TestClock.START)
				.then();
	}
}
