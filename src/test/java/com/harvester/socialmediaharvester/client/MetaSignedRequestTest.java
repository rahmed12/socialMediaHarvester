package com.harvester.socialmediaharvester.client;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import org.junit.jupiter.api.Test;

import com.harvester.socialmediaharvester.model.Secret;
import com.harvester.socialmediaharvester.support.MetaSignedRequests;

/**
 * Meta signs its deauthorize and Data Deletion Request callbacks with the app secret: only a request whose
 * HMAC-SHA256 signature checks out names a Meta user.
 */
class MetaSignedRequestTest {

	private static final Secret APP_SECRET = new Secret("app-secret-for-signed-request-test");
	private static final String PAYLOAD = """
			{"algorithm":"HMAC-SHA256","expires":1291840400,"issued_at":1291836800,"user_id":"218471"}""";

	@Test
	void aRequestSignedWithTheAppSecretNamesItsUser() {
		String signed = MetaSignedRequests.sign(PAYLOAD, APP_SECRET.reveal());

		assertThat(MetaSignedRequest.userOf(signed, APP_SECRET)).contains("218471");
	}

	@Test
	void aRequestSignedWithAnotherSecretNamesNoOne() {
		String signed = MetaSignedRequests.sign(PAYLOAD, "someone-elses-secret");

		assertThat(MetaSignedRequest.userOf(signed, APP_SECRET)).isEmpty();
	}

	@Test
	void aPayloadChangedAfterSigningNamesNoOne() {
		String signed = MetaSignedRequests.sign(PAYLOAD, APP_SECRET.reveal());
		String otherPayload = Base64.getUrlEncoder().withoutPadding()
				.encodeToString(PAYLOAD.replace("218471", "999999").getBytes(StandardCharsets.UTF_8));
		String tampered = signed.substring(0, signed.indexOf('.') + 1) + otherPayload;

		assertThat(MetaSignedRequest.userOf(tampered, APP_SECRET)).isEmpty();
	}

	@Test
	void anotherAlgorithmNamesNoOne() {
		String signed = MetaSignedRequests.sign(PAYLOAD.replace("HMAC-SHA256", "none"), APP_SECRET.reveal());

		assertThat(MetaSignedRequest.userOf(signed, APP_SECRET)).isEmpty();
	}

	@Test
	void aPayloadWithoutAUserNamesNoOne() {
		String signed = MetaSignedRequests.sign("{\"algorithm\":\"HMAC-SHA256\"}", APP_SECRET.reveal());

		assertThat(MetaSignedRequest.userOf(signed, APP_SECRET)).isEmpty();
	}

	@Test
	void unsignedOrMalformedRequestsNameNoOne() {
		String payloadOnly = Base64.getUrlEncoder().withoutPadding()
				.encodeToString(PAYLOAD.getBytes(StandardCharsets.UTF_8));

		assertThat(MetaSignedRequest.userOf(null, APP_SECRET)).isEmpty();
		assertThat(MetaSignedRequest.userOf("", APP_SECRET)).isEmpty();
		assertThat(MetaSignedRequest.userOf(payloadOnly, APP_SECRET)).isEmpty();
		assertThat(MetaSignedRequest.userOf("." + payloadOnly, APP_SECRET)).isEmpty();
		assertThat(MetaSignedRequest.userOf("not base64!.%%%", APP_SECRET)).isEmpty();
		assertThat(MetaSignedRequest.userOf(MetaSignedRequests.sign("not json", APP_SECRET.reveal()), APP_SECRET))
				.isEmpty();
	}

	@Test
	void withoutAnAppSecretNoRequestChecksOut() {
		String signed = MetaSignedRequests.sign(PAYLOAD, " ");

		assertThat(MetaSignedRequest.userOf(signed, null)).isEmpty();
		assertThat(MetaSignedRequest.userOf(signed, new Secret(" "))).isEmpty();
	}
}
