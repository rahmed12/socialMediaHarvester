package com.harvester.socialmediaharvester.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;

/** The records that carry an owner's token through a Collection Run print it masked. */
class OwnerTokenMaskingTest {

	private static final String TOKEN = "ya29.owner-token-for-masking-test";

	@Test
	void ownerAccessPrintsTheTokenMasked() {
		String printed = new OwnerAccess(7, new Secret(TOKEN)).toString();

		assertThat(printed.contains(TOKEN)).as("the token is not printed").isFalse();
		assertThat(printed.contains(Secret.MASK)).isTrue();
	}

	@Test
	void aHarvestRequestPrintsTheOwnersTokenMasked() {
		String printed =
				new HarvestRequest("UCWJ2lWNubArHWmf3FIHbfcQ", Instant.EPOCH, List.of(), null, new Secret(TOKEN)).toString();

		assertThat(printed.contains(TOKEN)).as("the token is not printed").isFalse();
		assertThat(printed.contains(Secret.MASK)).isTrue();
	}

	@Test
	void anAuthorizationPrintsNoTokenEvenWhenRefreshed() {
		Authorization authorization = new Authorization(1L, 7, AuthorizationState.ACTIVE, "1102", "Jane Owner",
				Instant.EPOCH, null, null, TOKEN.getBytes(), TOKEN.getBytes(), Instant.EPOCH, null, null)
				.refreshedAt(Instant.EPOCH, TOKEN.getBytes(), Instant.EPOCH);

		assertThat(authorization.toString().contains(TOKEN)).as("the token is not printed").isFalse();
	}
}
