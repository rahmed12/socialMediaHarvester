package com.harvester.socialmediaharvester.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.UrlResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;
import org.springframework.core.io.support.SpringFactoriesLoader;
import org.springframework.util.StringUtils;

import com.harvester.socialmediaharvester.SocialMediaHarvesterApplication;

/** The startup check is wired in: it is the app's only environment post-processor, and it stops startup. */
class EnvironmentProfileCheckTest {

	@Test
	void theCheckIsTheAppsOnlyEnvironmentPostProcessor() throws IOException {
		List<String> ours = new ArrayList<>();
		Enumeration<URL> factoryFiles = getClass().getClassLoader()
				.getResources(SpringFactoriesLoader.FACTORIES_RESOURCE_LOCATION);
		for (URL factoryFile : Collections.list(factoryFiles)) {
			String registered = PropertiesLoaderUtils.loadProperties(new UrlResource(factoryFile))
					.getProperty(EnvironmentPostProcessor.class.getName(), "");
			StringUtils.commaDelimitedListToSet(registered).stream()
					.map(String::trim)
					.filter(name -> name.startsWith("com.harvester."))
					.forEach(ours::add);
		}

		assertThat(ours).containsExactly(EnvironmentProfileCheck.class.getName());
	}

	@Test
	void startingWithoutAProfileStops() {
		assertThatThrownBy(EnvironmentProfileCheckTest::startWithoutAProfile)
				.hasStackTraceContaining("No Spring profile is active. Set SPRING_PROFILES_ACTIVE");
	}

	private static void startWithoutAProfile() {
		Map<String, Object> variables = new HashMap<>(System.getenv());
		variables.remove("SPRING_PROFILES_ACTIVE");
		StandardEnvironment environment = new StandardEnvironment();
		environment.getPropertySources().replace(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
				new MapPropertySource(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, variables));
		environment.getPropertySources().replace(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME,
				new MapPropertySource(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME, new HashMap<>()));
		SpringApplication app = new SpringApplication(SocialMediaHarvesterApplication.class);
		app.setEnvironment(environment);
		app.run().close();
	}
}
