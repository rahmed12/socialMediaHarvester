package com.harvester.socialmediaharvester.config;

import java.util.Arrays;
import java.util.List;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.properties.source.ConfigurationProperty;
import org.springframework.boot.context.properties.source.ConfigurationPropertyName;
import org.springframework.boot.context.properties.source.ConfigurationPropertySource;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.origin.Origin;
import org.springframework.boot.origin.PropertySourceOrigin;
import org.springframework.boot.origin.TextResourceOrigin;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;

/**
 * A leftover override such as {@code HARVESTER_DB_NAME=harvester_prod} would start the app under
 * one profile while connecting to another profile's database, so only the YAML files may choose it.
 */
public class DatabaseTargetCheck implements EnvironmentPostProcessor, Ordered {

	private static final String SHARED_CONFIG_FILE = "application.yml";
	private static final List<String> CONNECTION_URLS = List.of("spring.r2dbc.url", "spring.flyway.url");

	@Override
	public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
		String profileConfigFile = "application-" + environment.getActiveProfiles()[0] + ".yml";
		for (String key : databaseKeys()) {
			requireSetOnlyIn(environment, key, profileConfigFile);
		}
		for (String key : CONNECTION_URLS) {
			requireSetOnlyIn(environment, key, SHARED_CONFIG_FILE);
		}
	}

	private static List<String> databaseKeys() {
		return Arrays.stream(DatabaseProperties.class.getRecordComponents())
				.map(component -> DatabaseProperties.PREFIX + "." + component.getName())
				.toList();
	}

	private static void requireSetOnlyIn(ConfigurableEnvironment environment, String key, String configFile) {
		ConfigurationProperty winner = winningProperty(environment, ConfigurationPropertyName.of(key));
		if (winner != null && !configFile.equals(fileName(winner.getOrigin()))) {
			throw new IllegalStateException(key + " is set from somewhere other than " + configFile
					+ " (" + describe(winner.getOrigin()) + "). Remove that override: "
					+ "the profile's YAML file chooses the database.");
		}
	}

	private static ConfigurationProperty winningProperty(ConfigurableEnvironment environment,
			ConfigurationPropertyName name) {
		Iterable<ConfigurationPropertySource> sources = ConfigurationPropertySources.get(environment);
		for (ConfigurationPropertySource source : sources) {
			ConfigurationProperty property = source.getConfigurationProperty(name);
			if (property != null) {
				return property;
			}
		}
		return null;
	}

	private static String fileName(Origin origin) {
		Origin located = origin instanceof PropertySourceOrigin wrapper ? wrapper.getOrigin() : origin;
		if (located instanceof TextResourceOrigin text && text.getResource() != null) {
			return text.getResource().getFilename();
		}
		return null;
	}

	private static String describe(Origin origin) {
		return origin == null ? "an unknown source" : origin.toString();
	}

	@Override
	public int getOrder() {
		return Ordered.LOWEST_PRECEDENCE;
	}
}
