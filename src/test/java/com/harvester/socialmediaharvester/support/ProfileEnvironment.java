package com.harvester.socialmediaharvester.support;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.boot.bootstrap.DefaultBootstrapContext;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.core.io.DefaultResourceLoader;

/** Leaves out the database address the agent jobs set for their app, which would win over every profile's. */
public final class ProfileEnvironment {

	static final List<String> DATABASE_ADDRESS_VARIABLES = List.of("HARVESTER_DB_HOST", "HARVESTER_DB_PORT");

	private ProfileEnvironment() {
	}

	public static StandardEnvironment of(String profile) {
		return of(profile, Map.of());
	}

	public static StandardEnvironment of(String profile, Map<String, String> addedShellVariables) {
		StandardEnvironment environment = new StandardEnvironment();
		Map<String, Object> systemEnvironment = new HashMap<>(environment.getSystemEnvironment());
		DATABASE_ADDRESS_VARIABLES.forEach(systemEnvironment::remove);
		systemEnvironment.putAll(addedShellVariables);
		String name = StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME;
		environment.getPropertySources().replace(name, new SystemEnvironmentPropertySource(name, systemEnvironment));
		ConfigDataEnvironmentPostProcessor.applyTo(environment, new DefaultResourceLoader(),
				new DefaultBootstrapContext(), profile);
		return environment;
	}
}
