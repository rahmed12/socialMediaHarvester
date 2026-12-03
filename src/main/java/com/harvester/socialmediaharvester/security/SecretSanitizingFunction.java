package com.harvester.socialmediaharvester.security;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import org.springframework.boot.actuate.endpoint.SanitizableData;
import org.springframework.boot.actuate.endpoint.SanitizingFunction;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.EnumerablePropertySource;
import org.springframework.util.StringUtils;

import com.harvester.socialmediaharvester.model.Secret;

/**
 * Masks secrets as {@code ****} in Actuator {@code env} and {@code configprops}: any key containing secret, token,
 * password or key, every {@code PLATFORM_SEC_*} and {@code DB_PASSWORD_HARVEST*} variable, and any value that holds
 * one of those variables' values under another key (a property that reads {@code ${PLATFORM_SEC_...}}).
 */
public class SecretSanitizingFunction implements SanitizingFunction {

	private static final List<String> SECRET_VARIABLE_PREFIXES = List.of("PLATFORM_SEC_", "DB_PASSWORD_HARVEST");
	private static final List<String> SECRET_KEY_WORDS = List.of("secret", "token", "password", "key");

	private final List<String> secretValues;

	/** Reads the secret variables' values once, so a property reading one of them can be recognised. */
	public SecretSanitizingFunction(ConfigurableEnvironment environment) {
		this.secretValues = environment.getPropertySources().stream()
				.filter(EnumerablePropertySource.class::isInstance)
				.map(source -> (EnumerablePropertySource<?>) source)
				.flatMap(source -> Arrays.stream(source.getPropertyNames())
						.filter(SecretSanitizingFunction::isSecretVariable)
						.map(source::getProperty))
				.filter(Objects::nonNull)
				.map(Object::toString)
				.filter(StringUtils::hasText)
				.distinct()
				.toList();
	}

	@Override
	public SanitizableData apply(SanitizableData data) {
		if (data.getValue() == null) {
			return data;
		}
		if (isSecretKey(data.getKey()) || holdsSecretValue(data.getValue())) {
			return data.withValue(Secret.MASK);
		}
		return data;
	}

	private static boolean isSecretVariable(String name) {
		return SECRET_VARIABLE_PREFIXES.stream().anyMatch(name::startsWith);
	}

	private static boolean isSecretKey(String key) {
		String lowerCaseKey = key.toLowerCase(Locale.ROOT);
		return isSecretVariable(key) || SECRET_KEY_WORDS.stream().anyMatch(lowerCaseKey::contains);
	}

	private boolean holdsSecretValue(Object value) {
		String text = value.toString();
		return secretValues.stream().anyMatch(text::contains);
	}
}
