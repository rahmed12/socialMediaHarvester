package com.harvester.socialmediaharvester.support;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;

import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

/**
 * Puts {@value #TEST_CONFIG} just above the environment variables, which Spring ranks over profile files, so the shell
 * that runs the build can't change a test setting. Its placeholders still read them; test and system properties win.
 */
class TestSettingsInitializer implements ApplicationContextInitializer<ConfigurableApplicationContext> {

	static final String TEST_CONFIG = "application-test.yml";

	@Override
	public void initialize(ConfigurableApplicationContext context) {
		context.getEnvironment().getPropertySources()
				.addBefore(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, testSettings());
	}

	/** {@value #TEST_CONFIG}, a single YAML document. */
	static PropertySource<?> testSettings() {
		try {
			List<PropertySource<?>> documents = new YamlPropertySourceLoader().load(TEST_CONFIG,
					new ClassPathResource(TEST_CONFIG));
			if (documents.size() != 1) {
				throw new IllegalStateException(TEST_CONFIG + " must hold one YAML document, not " + documents.size());
			}
			return documents.get(0);
		}
		catch (IOException failure) {
			throw new UncheckedIOException("Could not read " + TEST_CONFIG, failure);
		}
	}
}
