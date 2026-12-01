package com.harvester.socialmediaharvester.support;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;

/** The first Admin's cached hash always belongs to the password the context asks for. */
class HarnessResetPasswordHashTest {

	private final PasswordEncoder encoder = PasswordEncoderFactories.createDelegatingPasswordEncoder();

	@Test
	void aDifferentPasswordGetsItsOwnHash() {
		HarnessReset.firstAdminPasswordHash(encoder, "one-context-password");

		String hash = HarnessReset.firstAdminPasswordHash(encoder, "another-context-password");

		assertThat(encoder.matches("another-context-password", hash)).isTrue();
	}

	@Test
	void theSamePasswordIsHashedOnce() {
		String first = HarnessReset.firstAdminPasswordHash(encoder, "the-same-password");

		assertThat(HarnessReset.firstAdminPasswordHash(encoder, "the-same-password")).isSameAs(first);
	}
}
