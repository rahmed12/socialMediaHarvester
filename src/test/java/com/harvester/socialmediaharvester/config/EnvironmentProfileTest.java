package com.harvester.socialmediaharvester.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.boot.bootstrap.DefaultBootstrapContext;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.DefaultResourceLoader;

/** The profile names people type, the enum, and the profile YAML files stay in step. */
class EnvironmentProfileTest {

	// Written out on purpose: these are the names documented for SPRING_PROFILES_ACTIVE.
	@Test
	void theProfileNamesPeopleTypeAreUnchanged() {
		List<String> names = Arrays.stream(EnvironmentProfile.values())
				.map(EnvironmentProfile::profileName)
				.toList();

		assertThat(names).containsExactly("local", "dev", "prod", "test");
	}

	@ParameterizedTest
	@EnumSource(EnvironmentProfile.class)
	void everyProfilePassesTheStartupChecksAndNamesItsDatabaseInItsOwnYaml(EnvironmentProfile profile) {
		StandardEnvironment environment = new StandardEnvironment();
		ConfigDataEnvironmentPostProcessor.applyTo(environment, new DefaultResourceLoader(),
				new DefaultBootstrapContext(), profile.profileName());

		assertThatCode(() -> {
			new ActiveProfileCheck().postProcessEnvironment(environment, null);
			new DatabaseTargetCheck().postProcessEnvironment(environment, null);
		}).doesNotThrowAnyException();
		assertThat(Binder.get(environment).bind(DatabaseProperties.PREFIX + ".name", String.class).orElse(""))
				.isNotBlank();
	}
}
