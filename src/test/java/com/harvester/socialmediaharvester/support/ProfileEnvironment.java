package com.harvester.socialmediaharvester.support;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.boot.bootstrap.DefaultBootstrapContext;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.core.io.DefaultResourceLoader;

/**
 * A profile's settings as the app reads them: its files under the shell's variables, less the database host and port
 * the agent workflows set for the app they start (.github/actions/agent-database), which would win in every profile.
 */
public final class ProfileEnvironment {

	static final List<String> AGENT_DATABASE_VARIABLES = List.of("HARVESTER_DB_HOST", "HARVESTER_DB_PORT");

	private ProfileEnvironment() {
	}

	public static StandardEnvironment of(String profile) {
		return of(profile, Map.of());
	}

	/** With {@code variables} set in the shell as well. */
	public static StandardEnvironment of(String profile, Map<String, String> variables) {
		StandardEnvironment environment = new StandardEnvironment();
		Map<String, Object> systemEnvironment = new HashMap<>(environment.getSystemEnvironment());
		AGENT_DATABASE_VARIABLES.forEach(systemEnvironment::remove);
		systemEnvironment.putAll(variables);
		String name = StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME;
		environment.getPropertySources().replace(name, new SystemEnvironmentPropertySource(name, systemEnvironment));
		ConfigDataEnvironmentPostProcessor.applyTo(environment, new DefaultResourceLoader(),
				new DefaultBootstrapContext(), profile);
		return environment;
	}
}
