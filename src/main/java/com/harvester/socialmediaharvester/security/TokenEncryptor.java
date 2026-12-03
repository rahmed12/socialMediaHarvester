package com.harvester.socialmediaharvester.security;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import com.harvester.socialmediaharvester.config.TokenEncryptionProperties;
import com.harvester.socialmediaharvester.model.Secret;

/**
 * Encrypts owner tokens with AES-GCM before they are stored, so a database dump holds no usable token. Each
 * sealed token is a fresh 12-byte nonce followed by the ciphertext and its 128-bit tag. Losing the key means every
 * Authorization must be granted again.
 */
public class TokenEncryptor {

	private static final String CIPHER = "AES/GCM/NoPadding";
	private static final int KEY_BYTES = 32;
	private static final int NONCE_BYTES = 12;
	private static final int TAG_BITS = 128;

	private final SecretKey key;
	private final SecureRandom random = new SecureRandom();

	/** Fails when a key is supplied but is not 32 bytes in base64; the message names the variable, never the value. */
	public TokenEncryptor(TokenEncryptionProperties settings) {
		this.key = keyOf(settings.key());
	}

	private static SecretKey keyOf(Secret supplied) {
		if (supplied == null || supplied.reveal() == null || supplied.reveal().isBlank()) {
			return null;
		}
		byte[] bytes;
		try {
			bytes = Base64.getDecoder().decode(supplied.reveal().trim());
		}
		catch (IllegalArgumentException notBase64) {
			throw invalidKey();
		}
		if (bytes.length != KEY_BYTES) {
			throw invalidKey();
		}
		return new SecretKeySpec(bytes, "AES");
	}

	private static IllegalStateException invalidKey() {
		return new IllegalStateException(TokenEncryptionProperties.KEY_VARIABLE
				+ " must be 32 random bytes, base64-encoded (for example: openssl rand -base64 32)");
	}

	public byte[] encrypt(Secret token) {
		byte[] nonce = new byte[NONCE_BYTES];
		random.nextBytes(nonce);
		byte[] sealed = run(Cipher.ENCRYPT_MODE, nonce, token.reveal().getBytes(StandardCharsets.UTF_8));
		return ByteBuffer.allocate(NONCE_BYTES + sealed.length).put(nonce).put(sealed).array();
	}

	/** Fails when the token was not sealed with this key or was changed since. */
	public Secret decrypt(byte[] stored) {
		ByteBuffer buffer = ByteBuffer.wrap(stored);
		byte[] nonce = new byte[NONCE_BYTES];
		buffer.get(nonce);
		byte[] sealed = new byte[buffer.remaining()];
		buffer.get(sealed);
		return new Secret(new String(run(Cipher.DECRYPT_MODE, nonce, sealed), StandardCharsets.UTF_8));
	}

	private byte[] run(int mode, byte[] nonce, byte[] input) {
		if (key == null) {
			throw new IllegalStateException("Set " + TokenEncryptionProperties.KEY_VARIABLE
					+ " to store owner tokens (32 random bytes, base64-encoded)");
		}
		try {
			Cipher cipher = Cipher.getInstance(CIPHER);
			cipher.init(mode, key, new GCMParameterSpec(TAG_BITS, nonce));
			return cipher.doFinal(input);
		}
		catch (GeneralSecurityException failure) {
			throw new IllegalStateException("Owner token could not be " + (mode == Cipher.ENCRYPT_MODE
					? "encrypted" : "decrypted"), failure);
		}
	}
}
