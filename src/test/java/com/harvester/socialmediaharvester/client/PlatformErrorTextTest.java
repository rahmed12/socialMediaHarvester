package com.harvester.socialmediaharvester.client;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PlatformErrorTextTest {

	@Test
	void aPlainMessageIsKeptOnOneLine() {
		assertThat(PlatformErrorText.message("(#100) Invalid parameter\nfeed\r\n"))
				.isEqualTo("(#100) Invalid parameter feed");
	}

	@Test
	void noMessageIsEmpty() {
		assertThat(PlatformErrorText.message(null)).isEmpty();
		assertThat(PlatformErrorText.message(" ")).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = { "Malformed access_token", "Invalid appsecret_proof provided in the API argument",
			"Bad token EAAGm0PX4ZCpsBAKZCZBhxyz", "Token ya29.a0AfH6SMB was refused",
			"API key AIzaSyA1b2C3d4E5f6G7h8 not valid",
			"proof 3f2a9c0e1b7d4a5f6e8c9b0a1d2e3f4a5b6c7d8e9f0a1b2c3d4e5f6a7b8c9d0e is wrong" })
	void aMessageThatCouldHoldACredentialIsLeftOut(String message) {
		assertThat(PlatformErrorText.message(message)).isEqualTo(PlatformErrorText.WITHHELD);
	}

	@Test
	void aLongMessageIsCut() {
		assertThat(PlatformErrorText.message("word ".repeat(100))).hasSize(303).endsWith("...");
	}

	@Test
	void anIdentifierIsKeptOnlyWhenItIsOne() {
		assertThat(PlatformErrorText.identifier("OAuthException")).isEqualTo("OAuthException");
		assertThat(PlatformErrorText.identifier("A7hJk2LmN3pQ4rS5tU6vW7x")).isEqualTo("A7hJk2LmN3pQ4rS5tU6vW7x");
		assertThat(PlatformErrorText.identifier("two words")).isEmpty();
		assertThat(PlatformErrorText.identifier(null)).isEmpty();
	}
}
