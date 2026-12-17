package com.harvester.socialmediaharvester.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;

/** The shell that runs the build can't change a setting application-test.yml gives (#126). */
@AppTest
class TestSettingsRankTest {

	@Autowired
	ConfigurableEnvironment environment;

	@Test
	void theTestSettingsRankAboveTheEnvironmentVariables() {
		List<String> highestFirst = environment.getPropertySources().stream().map(PropertySource::getName).toList();
		int testSettings = highestFirst.stream().filter(name -> name.contains("application-test.yml")).findFirst()
				.map(highestFirst::indexOf).orElseThrow();

		assertThat(testSettings).as("rank of application-test.yml in %s", highestFirst)
				.isLessThan(highestFirst.indexOf(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME));
	}
}
