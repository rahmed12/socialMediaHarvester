package com.harvester.socialmediaharvester.support;

import static com.harvester.socialmediaharvester.support.YamlPropertySourceFactory.TEST_CONFIG;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.test.context.TestPropertySource;

import com.harvester.socialmediaharvester.config.FirstAdminProperties;

/** The shell that runs the build can't change a setting application-test.yml gives (#126). */
@AppTest
class TestSettingsRankTest {

	private static final String USERNAME = FirstAdminProperties.PREFIX + ".username";

	@Autowired
	ConfigurableEnvironment environment;

	@Test
	void theTestSettingsRankAboveTheEnvironmentVariables() {
		List<String> highestFirst = environment.getPropertySources().stream().map(PropertySource::getName).toList();
		int testSettings = IntStream.range(0, highestFirst.size())
				.filter(rank -> highestFirst.get(rank).contains(TEST_CONFIG))
				.findFirst()
				.orElseThrow();

		assertThat(testSettings).as("rank of %s in %s", TEST_CONFIG, highestFirst)
				.isLessThan(highestFirst.indexOf(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME));
	}

	@Nested
	@TestPropertySource(properties = USERNAME + "=from.a.test.property")
	class ATestsOwnProperties {

		@Autowired
		ConfigurableEnvironment environment;

		@Test
		void winOverTheTestSettings() {
			assertThat(environment.getProperty(USERNAME)).isEqualTo("from.a.test.property");
		}
	}
}
