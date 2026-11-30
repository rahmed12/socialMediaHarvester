package com.harvester.socialmediaharvester.config;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.PropertySource;
import org.springframework.util.StringUtils;

/**
 * Without its login variable Spring would sign in as the literal "${...}" text and fail with a misleading
 * authentication error, so a missing one stops startup first. Messages name variables, never values.
 */
public class DatabaseCredentialsCheck implements EnvironmentPostProcessor, Ordered {

	private static final List<String> LOGIN_KEYS =
			List.of(DatabaseProperties.PREFIX + ".username", DatabaseProperties.PREFIX + ".password");
	private static final Pattern VARIABLE = Pattern.compile("\\$\\{([^}:]+)}");

	@Override
	public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
		String profileConfigFile = EnvironmentProfile.configFileFor(environment.getActiveProfiles()[0]);
		for (String key : LOGIN_KEYS) {
			Object written = writtenValue(environment, key);
			if (written == null) {
				throw new IllegalStateException(profileConfigFile + " does not set " + key
						+ ", so the app has no database login.");
			}
			Matcher variable = VARIABLE.matcher(written.toString());
			while (variable.find()) {
				if (!StringUtils.hasText(environment.getProperty(variable.group(1)))) {
					throw new IllegalStateException("Environment variable " + variable.group(1) + " is not set. "
							+ profileConfigFile + " reads the database login from it; set it before starting the app.");
				}
			}
		}
	}

	/** The value as written in its source, before any "${...}" in it is filled in. */
	private static Object writtenValue(ConfigurableEnvironment environment, String key) {
		for (PropertySource<?> source : environment.getPropertySources()) {
			Object value = source.getProperty(key);
			if (value != null) {
				return value;
			}
		}
		return null;
	}

	@Override
	public int getOrder() {
		return Ordered.LOWEST_PRECEDENCE;
	}
}
