package com.harvester.socialmediaharvester.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;

import org.junit.jupiter.api.Test;

/** A Connect Link's token opens it, so its text form never shows the token. */
class ConnectLinkMaskingTest {

	private static final String TOKEN = "connect-link-token-for-masking-test";

	@Test
	void aConnectLinkPrintsItsTokenMasked() {
		String printed = new ConnectLink(1L, new Secret(TOKEN), 7, Instant.EPOCH, Instant.EPOCH.plusSeconds(60), null)
				.toString();

		assertThat(printed.contains(TOKEN)).as("the token is not printed").isFalse();
		assertThat(printed.contains(Secret.MASK)).isTrue();
	}
}
