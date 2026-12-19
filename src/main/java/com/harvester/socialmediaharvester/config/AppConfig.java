package com.harvester.socialmediaharvester.config;

import java.time.Clock;

import org.springframework.boot.actuate.endpoint.SanitizingFunction;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.harvester.socialmediaharvester.security.SecretSanitizingFunction;
import com.harvester.socialmediaharvester.security.TokenEncryptor;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({ FirstAdminProperties.class, DatabaseProperties.class, ConnectProperties.class,
		TokenEncryptionProperties.class, PostListProperties.class, SchedulerProperties.class,
		AuthorizationProperties.class, PurgeProperties.class, CollectionRunsScreenProperties.class,
		AlertProperties.class })
public class AppConfig {

	/** The one source of "now"; tests replace it to move time. */
	@Bean
	Clock clock() {
		return Clock.systemUTC();
	}

	/** Stores passwords hashed (bcrypt by default, prefixed with the algorithm id). */
	@Bean
	PasswordEncoder passwordEncoder() {
		return PasswordEncoderFactories.createDelegatingPasswordEncoder();
	}

	/** The built frontend's index page: every page path answers with it, a page a role may not open too. */
	@Bean
	Resource frontendIndex() {
		return new ClassPathResource("static/index.html");
	}

	/** Actuator env and configprops show secrets as ****. */
	@Bean
	SanitizingFunction secretSanitizingFunction(ConfigurableEnvironment environment) {
		return new SecretSanitizingFunction(environment);
	}

	/** Owner tokens are stored AES-GCM encrypted; a supplied key that is not 32 bytes stops startup. */
	@Bean
	@Profile("!local")
	TokenEncryptor tokenEncryptor(TokenEncryptionProperties settings) {
		return new TokenEncryptor(settings);
	}
}
