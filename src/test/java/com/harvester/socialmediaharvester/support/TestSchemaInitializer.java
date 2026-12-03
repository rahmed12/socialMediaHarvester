package com.harvester.socialmediaharvester.support;

import java.util.Map;

import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;

import com.harvester.socialmediaharvester.config.TestRunSchemaName;

/** Gives every app test context this run's schema name, which the test profile's YAML points Flyway and R2DBC at. */
class TestSchemaInitializer implements ApplicationContextInitializer<ConfigurableApplicationContext> {

	@Override
	public void initialize(ConfigurableApplicationContext context) {
		context.getEnvironment().getPropertySources().addLast(new MapPropertySource("testSchema",
				Map.of(TestRunSchemaName.PROPERTY, TestSchema.thisRunName().value())));
	}
}
