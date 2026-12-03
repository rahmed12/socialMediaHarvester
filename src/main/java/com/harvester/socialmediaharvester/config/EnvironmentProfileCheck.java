package com.harvester.socialmediaharvester.config;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.core.io.ResourceLoader;

/**
 * Stops startup unless exactly one environment profile is active with its config file, database settings
 * and login variables in place. The rules live in {@link EnvironmentProfile#checkActive}.
 */
public class EnvironmentProfileCheck implements EnvironmentPostProcessor {

	@Override
	public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
		EnvironmentProfile.checkActive(environment, resourceLoader(application));
	}

	private static ResourceLoader resourceLoader(SpringApplication application) {
		if (application == null || application.getResourceLoader() == null) {
			return new DefaultResourceLoader();
		}
		return application.getResourceLoader();
	}
}
