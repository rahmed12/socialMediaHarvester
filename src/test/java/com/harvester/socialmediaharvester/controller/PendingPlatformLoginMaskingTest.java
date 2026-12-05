package com.harvester.socialmediaharvester.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.harvester.socialmediaharvester.controller.ConnectPageController.PendingGrant;
import com.harvester.socialmediaharvester.controller.ConnectPageController.PendingPlatformLogin;
import com.harvester.socialmediaharvester.model.PlatformGrant;
import com.harvester.socialmediaharvester.model.PlatformUser;
import com.harvester.socialmediaharvester.model.Secret;

/** What the browser session holds between Connect steps prints neither the link's token nor the OAuth state. */
class PendingPlatformLoginMaskingTest {

	private static final String LINK_TOKEN = "connect-link-token-for-masking-test";
	private static final String STATE = "oauth-state-for-masking-test";

	@Test
	void aPlatformLoginUnderWayPrintsTheLinkTokenAndTheStateMasked() {
		String printed = new PendingPlatformLogin(new Secret(LINK_TOKEN), "youtube", new Secret(STATE)).toString();

		assertThat(printed.contains(LINK_TOKEN)).as("the link token is not printed").isFalse();
		assertThat(printed.contains(STATE)).as("the state is not printed").isFalse();
		assertThat(printed.contains(Secret.MASK)).isTrue();
	}

	@Test
	void aGrantWaitingForThePickPrintsTheLinkTokenMasked() {
		PlatformGrant grant = new PlatformGrant(new PlatformUser("1102", "Jane Owner"), null, List.of());
		String printed = new PendingGrant(new Secret(LINK_TOKEN), "youtube", grant).toString();

		assertThat(printed.contains(LINK_TOKEN)).as("the link token is not printed").isFalse();
		assertThat(printed.contains(Secret.MASK)).isTrue();
	}

	@Test
	void theStateMatchesOnlyTheSameValueOnTheSamePlatform() {
		PendingPlatformLogin pending = new PendingPlatformLogin(new Secret(LINK_TOKEN), "youtube", new Secret(STATE));

		assertThat(pending.matches("youtube", STATE)).isTrue();
		assertThat(pending.matches("youtube", STATE + "x")).isFalse();
		assertThat(pending.matches("facebook", STATE)).isFalse();
		assertThat(pending.matches("youtube", null)).isFalse();
	}
}
