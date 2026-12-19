package com.harvester.socialmediaharvester.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ApplicationContext;

import com.harvester.socialmediaharvester.model.Secret;
import com.harvester.socialmediaharvester.security.TokenEncryptor;

class LocalTokenEncryptionConfigTest {

	private static final String A_SET_KEY = "c2V0LWtleS1vZi10aGUtcGVyc29uLTMyLWJ5dGVzISE=";
	private static final Secret AN_OWNER_TOKEN = new Secret("an-owner-token");

	@Test
	void underLocalABlankKeyGivesWayToThePlaceholderKey() {
		tokenEncryption("local", "").run(started -> assertThat(storedWithKey(started,
				LocalTokenEncryptionConfig.PLACEHOLDER_KEY)).isTrue());
	}

	@Test
	void underLocalASetKeyIsTheOneOwnerTokensAreStoredWith() {
		tokenEncryption("local", A_SET_KEY).run(started -> assertThat(storedWithKey(started, A_SET_KEY)).isTrue());
	}

	@Test
	void underDevABlankKeyStillStoresNoOwnerToken() {
		tokenEncryption("dev", "").run(started -> assertThatIllegalStateException()
				.isThrownBy(() -> started.getBean(TokenEncryptor.class).encrypt(AN_OWNER_TOKEN))
				.withMessageStartingWith("Set " + TokenEncryptionProperties.KEY_VARIABLE));
	}

	private static ApplicationContextRunner tokenEncryption(String profile, String key) {
		return new ApplicationContextRunner()
				.withInitializer(new ConfigDataApplicationContextInitializer())
				.withPropertyValues("spring.profiles.active=" + profile,
						TokenEncryptionProperties.KEY_VARIABLE + "=" + key)
				.withUserConfiguration(AppConfig.class, LocalTokenEncryptionConfig.class);
	}

	private static boolean storedWithKey(ApplicationContext started, String key) {
		byte[] stored = started.getBean(TokenEncryptor.class).encrypt(AN_OWNER_TOKEN);
		TokenEncryptor withTheKey = new TokenEncryptor(new TokenEncryptionProperties(new Secret(key)));
		return withTheKey.decrypt(stored).equals(AN_OWNER_TOKEN);
	}
}
