package com.harvester.socialmediaharvester.config;

import java.util.Arrays;
import java.util.List;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.core.io.ResourceLoader;

/** The profile chooses the database, so Spring's implicit {@code default} profile must never run. */
public class ActiveProfileCheck implements EnvironmentPostProcessor, Ordered {

	private static final String PROFILE_CHOICES = EnvironmentProfile.choices();

	@Override
	public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
		String[] active = environment.getActiveProfiles();
		if (active.length == 0) {
			throw new IllegalStateException("No Spring profile is active. Set SPRING_PROFILES_ACTIVE to "
					+ PROFILE_CHOICES + " before starting the app.");
		}
		List<String> unknown = Arrays.stream(active)
				.filter(ActiveProfileCheck::isUnknown)
				.toList();
		if (!unknown.isEmpty()) {
			throw new IllegalStateException("Unknown Spring profile " + unknown + ". Set SPRING_PROFILES_ACTIVE to "
					+ PROFILE_CHOICES + ".");
		}
		if (active.length > 1) {
			throw new IllegalStateException("Only one environment profile may be active, but "
					+ Arrays.toString(active) + " are. Set SPRING_PROFILES_ACTIVE to one of " + PROFILE_CHOICES + ".");
		}
		String profileConfigFile = EnvironmentProfile.configFileFor(active[0]);
		if (!resourceLoader(application).getResource("classpath:" + profileConfigFile).exists()) {
			throw new IllegalStateException("Profile [" + active[0] + "] has no " + profileConfigFile
					+ " in this build, so nothing names its database. Set SPRING_PROFILES_ACTIVE to "
					+ PROFILE_CHOICES + ".");
		}
	}

	private static ResourceLoader resourceLoader(SpringApplication application) {
		if (application == null || application.getResourceLoader() == null) {
			return new DefaultResourceLoader();
		}
		return application.getResourceLoader();
	}

	private static boolean isUnknown(String profile) {
		return !EnvironmentProfile.isEnvironmentProfile(profile);
	}

	@Override
	public int getOrder() {
		return Ordered.LOWEST_PRECEDENCE - 1;
	}
}
