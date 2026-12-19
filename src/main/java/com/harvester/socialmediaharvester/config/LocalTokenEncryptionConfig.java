package com.harvester.socialmediaharvester.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

import com.harvester.socialmediaharvester.model.Secret;
import com.harvester.socialmediaharvester.security.TokenEncryptor;

@Configuration(proxyBeanMethods = false)
@Profile("local")
public class LocalTokenEncryptionConfig {

	static final String PLACEHOLDER_KEY = "bG9jYWwtcHJvZmlsZS1wbGFjZWhvbGRlci1rZXktMzI=";

	/** Falls back in code, not YAML: a ${...:default} keeps a key variable that is set but empty. */
	@Bean
	TokenEncryptor tokenEncryptor(TokenEncryptionProperties settings) {
		return new TokenEncryptor(settings.hasKey() ? settings
				: new TokenEncryptionProperties(new Secret(PLACEHOLDER_KEY)));
	}
}
