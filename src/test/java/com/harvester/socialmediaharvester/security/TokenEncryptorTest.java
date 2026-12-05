package com.harvester.socialmediaharvester.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;

import org.junit.jupiter.api.Test;

import com.harvester.socialmediaharvester.config.TokenEncryptionProperties;
import com.harvester.socialmediaharvester.model.Secret;

/** Owner tokens are stored AES-GCM encrypted with the configured key. */
class TokenEncryptorTest {

	private static final String KEY = Base64.getEncoder().encodeToString(new byte[32]);
	private static final String TOKEN = "ya29.owner-access-token-for-tests";

	private final TokenEncryptor encryptor = encryptorWith(KEY);

	@Test
	void aSealedTokenOpensAgainWithTheSameKey() {
		byte[] sealed = encryptor.encrypt(new Secret(TOKEN));

		assertThat(TOKEN.equals(encryptor.decrypt(sealed).reveal())).isTrue();
	}

	@Test
	void theSealedFormHoldsNoPlainTextAndDiffersEachTime() {
		byte[] first = encryptor.encrypt(new Secret(TOKEN));
		byte[] second = encryptor.encrypt(new Secret(TOKEN));

		assertThat(new String(first, StandardCharsets.ISO_8859_1).contains(TOKEN)).isFalse();
		assertThat(Arrays.equals(first, second)).isFalse();
	}

	@Test
	void aChangedTokenIsRefused() {
		byte[] sealed = encryptor.encrypt(new Secret(TOKEN));
		sealed[sealed.length - 1] ^= 1;

		assertThatThrownBy(() -> encryptor.decrypt(sealed)).isInstanceOf(IllegalStateException.class);
	}

	@Test
	void anotherKeyCannotOpenIt() {
		byte[] sealed = encryptor.encrypt(new Secret(TOKEN));
		byte[] otherKey = new byte[32];
		otherKey[0] = 1;

		assertThatThrownBy(() -> encryptorWith(Base64.getEncoder().encodeToString(otherKey)).decrypt(sealed))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void aKeyOfTheWrongSizeStopsStartupNamingTheVariableOnly() {
		String shortKey = Base64.getEncoder().encodeToString(new byte[16]);

		assertThatThrownBy(() -> encryptorWith(shortKey))
				.hasMessageContaining(TokenEncryptionProperties.KEY_VARIABLE)
				.satisfies(failure -> assertThat(failure.getMessage().contains(shortKey)).isFalse());
	}

	@Test
	void withoutAKeyStoringATokenFailsNamingTheVariable() {
		TokenEncryptor withoutKey = new TokenEncryptor(new TokenEncryptionProperties(new Secret("")));

		assertThatThrownBy(() -> withoutKey.encrypt(new Secret(TOKEN)))
				.hasMessageContaining(TokenEncryptionProperties.KEY_VARIABLE);
	}

	private static TokenEncryptor encryptorWith(String key) {
		return new TokenEncryptor(new TokenEncryptionProperties(new Secret(key)));
	}
}
