package com.harvester.socialmediaharvester.platform.instagram;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

/**
 * Connect Instagram's Facebook Login for Business configuration, as {@code platforms/instagram.yml} reads it: its own
 * variable, else the one shared by both Meta logins, else none.
 */
class InstagramLoginSettingsTest {

	private static final String SETTINGS_FILE = "platforms/instagram.yml";

	@Test
	void theOwnConfigurationIsUsedWhenSet() {
		assertThat(configId(Map.of("META_INSTA_CONFIG_ID", "own-config", "META_FLB_CONFIG_ID", "shared-config")))
				.isEqualTo("own-config");
	}

	@Test
	void theSharedMetaConfigurationIsUsedWhenTheOwnIsUnset() {
		assertThat(configId(Map.of("META_FLB_CONFIG_ID", "shared-config"))).isEqualTo("shared-config");
	}

	@Test
	void withNeitherSetThePermissionsAreAskedForByName() {
		assertThat(configId(Map.of())).isEmpty();
	}

	/** The config id bound from the settings file with these variables, and no others, in the environment. */
	private static String configId(Map<String, Object> variables) {
		StandardEnvironment environment = new StandardEnvironment();
		environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
		environment.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
		environment.getPropertySources().addFirst(new MapPropertySource("variables", variables));
		try {
			for (PropertySource<?> source : new YamlPropertySourceLoader().load(SETTINGS_FILE,
					new ClassPathResource(SETTINGS_FILE))) {
				environment.getPropertySources().addLast(source);
			}
		}
		catch (IOException failure) {
			throw new IllegalStateException("Could not read " + SETTINGS_FILE, failure);
		}
		return Binder.get(environment).bindOrCreate(InstagramLoginSettings.PREFIX, InstagramLoginSettings.class)
				.configId();
	}
}
