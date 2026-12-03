package com.harvester.socialmediaharvester.config;

import org.springframework.boot.flyway.autoconfigure.FlywayConnectionDetails;
import org.springframework.boot.flyway.autoconfigure.FlywayProperties;
import org.springframework.boot.r2dbc.autoconfigure.ConnectionFactoryOptionsBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.harvester.socialmediaharvester.model.Secret;

import io.r2dbc.spi.ConnectionFactoryOptions;

/**
 * R2DBC and Flyway log in with the database password held as a {@link Secret} in {@link DatabaseProperties}.
 * The password is revealed only here, as each connection is set up, and never sits in a {@code spring.*}
 * property; URL and user name still come from {@code spring.r2dbc.*} and {@code spring.flyway.*}.
 */
@Configuration(proxyBeanMethods = false)
public class DatabaseLoginConfig {

	@Bean
	ConnectionFactoryOptionsBuilderCustomizer r2dbcPasswordFromSecret(DatabaseProperties database) {
		return options -> {
			if (database.password() != null) {
				options.option(ConnectionFactoryOptions.PASSWORD, database.password().reveal());
			}
		};
	}

	/** Replaces Spring's own Flyway connection details, which would read {@code spring.flyway.password}. */
	@Bean
	FlywayConnectionDetails flywayConnectionDetails(FlywayProperties flyway, DatabaseProperties database) {
		return new FlywayConnectionDetails() {

			@Override
			public String getJdbcUrl() {
				return flyway.getUrl();
			}

			@Override
			public String getUsername() {
				return flyway.getUser();
			}

			@Override
			public String getPassword() {
				return database.password() == null ? null : database.password().reveal();
			}

			@Override
			public String toString() {
				return "FlywayConnectionDetails[url=" + getJdbcUrl() + ", user=" + getUsername() + ", password="
						+ Secret.MASK + "]";
			}
		};
	}
}
