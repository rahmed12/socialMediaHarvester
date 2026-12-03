package com.harvester.socialmediaharvester.support;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Signs a payload as Meta signs its callbacks: base64url HMAC-SHA256 signature, a dot, base64url JSON payload. */
public final class MetaSignedRequests {

	private MetaSignedRequests() {
	}

	public static String sign(String payloadJson, String appSecret) {
		Base64.Encoder base64 = Base64.getUrlEncoder().withoutPadding();
		String payload = base64.encodeToString(payloadJson.getBytes(StandardCharsets.UTF_8));
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(appSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
			return base64.encodeToString(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8))) + "." + payload;
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException(ex);
		}
	}

	/** A deauthorize or Data Deletion Request payload about this Meta user. */
	public static String aboutUser(String userId, String appSecret) {
		return sign("{\"algorithm\":\"HMAC-SHA256\",\"issued_at\":1767225600,\"user_id\":\"" + userId + "\"}",
				appSecret);
	}
}
