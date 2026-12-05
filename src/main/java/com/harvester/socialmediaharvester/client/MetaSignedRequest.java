package com.harvester.socialmediaharvester.client;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.Optional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import com.harvester.socialmediaharvester.model.Secret;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The {@code signed_request} Meta posts to its deauthorize and Data Deletion Request callbacks: a base64url
 * HMAC-SHA256 signature of the payload, keyed with the app secret, a dot, then the base64url JSON payload naming the
 * Meta user ({@code user_id}, app-scoped like the id our Meta login records as who granted an Authorization).
 */
public final class MetaSignedRequest {

	private static final String HMAC = "HmacSHA256";
	private static final String ALGORITHM = "HMAC-SHA256";
	private static final JsonMapper JSON = JsonMapper.builder().build();

	private MetaSignedRequest() {
	}

	/**
	 * The Meta user the request is about, when it is signed with this app secret; empty when it is unsigned,
	 * malformed or signed with another secret, or when no app secret is set.
	 */
	public static Optional<String> userOf(String signedRequest, Secret appSecret) {
		if (signedRequest == null || appSecret == null || appSecret.reveal() == null
				|| appSecret.reveal().isBlank()) {
			return Optional.empty();
		}
		int dot = signedRequest.indexOf('.');
		if (dot <= 0 || dot == signedRequest.length() - 1) {
			return Optional.empty();
		}
		String encodedPayload = signedRequest.substring(dot + 1);
		Optional<byte[]> signature = decoded(signedRequest.substring(0, dot));
		Optional<byte[]> payload = decoded(encodedPayload);
		if (signature.isEmpty() || payload.isEmpty()
				|| !MessageDigest.isEqual(signature.get(), hmac(encodedPayload, appSecret))) {
			return Optional.empty();
		}
		return user(payload.get());
	}

	private static Optional<String> user(byte[] payload) {
		try {
			JsonNode fields = JSON.readTree(payload);
			if (!ALGORITHM.equalsIgnoreCase(fields.path("algorithm").asString(""))) {
				return Optional.empty();
			}
			return Optional.ofNullable(fields.path("user_id").asString(null)).filter(id -> !id.isBlank());
		}
		catch (JacksonException ex) {
			return Optional.empty();
		}
	}

	private static Optional<byte[]> decoded(String base64Url) {
		try {
			return Optional.of(Base64.getUrlDecoder().decode(base64Url.replace("=", "")));
		}
		catch (IllegalArgumentException ex) {
			return Optional.empty();
		}
	}

	private static byte[] hmac(String encodedPayload, Secret appSecret) {
		try {
			Mac mac = Mac.getInstance(HMAC);
			mac.init(new SecretKeySpec(appSecret.reveal().getBytes(StandardCharsets.UTF_8), HMAC));
			return mac.doFinal(encodedPayload.getBytes(StandardCharsets.UTF_8));
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException("Could not check a Meta signed request's signature", ex);
		}
	}
}
