package com.harvester.socialmediaharvester.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import com.harvester.socialmediaharvester.model.Secret;

/**
 * The key owner tokens are encrypted with before they are stored. Needed only once an owner grants an
 * Authorization, so {@code security.TokenEncryptor} checks it is present; a supplied key is checked at startup.
 *
 * @param key 32 random bytes, base64-encoded, from {@value #KEY_VARIABLE}
 */
@ConfigurationProperties(TokenEncryptionProperties.PREFIX)
public record TokenEncryptionProperties(Secret key) {

	public static final String PREFIX = "harvester.token-encryption";

	public static final String KEY_VARIABLE = "PLATFORM_SEC_HARVESTER_TOKEN_ENCRYPTION_KEY";

	public boolean hasKey() {
		return key != null && key.reveal() != null && !key.reveal().isBlank();
	}
}
