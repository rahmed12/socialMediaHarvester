package com.harvester.socialmediaharvester.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

/** The app's time settings carry their unit in their name, keep their defaults, and refuse zero. */
class AppTimeSettingsTest {

	private final ApplicationContextRunner context = new ApplicationContextRunner()
			.withInitializer(started -> started.getEnvironment().getPropertySources().addLast(shared()))
			.withUserConfiguration(PropertiesOnly.class);

	@Test
	void theDefaultsAreTheSameAmountOfTimeAsBefore() {
		context.run(started -> {
			assertThat(started.getBean(FirstAdminProperties.class).startupTimeout()).isEqualTo(Duration.ofMinutes(1));
			assertThat(started.getBean(ConnectProperties.class).linkLifetime()).isEqualTo(Duration.ofHours(1));
			assertThat(started.getBean(PurgeProperties.class).checkInterval()).isEqualTo(Duration.ofMinutes(1));
			AlertProperties alerts = started.getBean(AlertProperties.class);
			assertThat(alerts.checkInterval()).isEqualTo(Duration.ofMinutes(1));
			assertThat(alerts.purgeOverdueAfter()).isEqualTo(Duration.ofHours(1));
			assertThat(alerts.purgeRunningTooLongAfter()).isEqualTo(Duration.ofHours(6));
			SchedulerProperties scheduler = started.getBean(SchedulerProperties.class);
			assertThat(scheduler.wakeUpInterval()).isEqualTo(Duration.ofSeconds(30));
			assertThat(scheduler.missedAfter()).isEqualTo(Duration.ofMinutes(10));
			assertThat(scheduler.staleRunAfter()).isEqualTo(Duration.ofHours(6));
			AuthorizationProperties authorizations = started.getBean(AuthorizationProperties.class);
			assertThat(authorizations.refreshMargin()).isEqualTo(Duration.ofMinutes(5));
			assertThat(authorizations.expiryCheckInterval()).isEqualTo(Duration.ofHours(1));
		});
	}

	@Test
	void eachKeyNamesItsUnit() {
		context.withPropertyValues("harvester.first-admin.startup-timeout-minutes=2",
				"harvester.connect.link-lifetime-hours=2", "harvester.purge.check-interval-millis=2",
				"harvester.alerts.check-interval-millis=3", "harvester.alerts.purge-overdue-after-hours=2",
				"harvester.alerts.purge-running-too-long-after-hours=3",
				"harvester.scheduler.wake-up-interval-seconds=2",
				"harvester.scheduler.missed-after-minutes=2", "harvester.scheduler.stale-run-after-hours=2",
				"harvester.authorizations.refresh-margin-minutes=2",
				"harvester.authorizations.expiry-check-interval-millis=2").run(started -> {
					assertThat(started.getBean(FirstAdminProperties.class).startupTimeout())
							.isEqualTo(Duration.ofMinutes(2));
					assertThat(started.getBean(ConnectProperties.class).linkLifetime()).isEqualTo(Duration.ofHours(2));
					assertThat(started.getBean(PurgeProperties.class).checkInterval()).isEqualTo(Duration.ofMillis(2));
					AlertProperties alerts = started.getBean(AlertProperties.class);
					assertThat(alerts.checkInterval()).isEqualTo(Duration.ofMillis(3));
					assertThat(alerts.purgeOverdueAfter()).isEqualTo(Duration.ofHours(2));
					assertThat(alerts.purgeRunningTooLongAfter()).isEqualTo(Duration.ofHours(3));
					SchedulerProperties scheduler = started.getBean(SchedulerProperties.class);
					assertThat(scheduler.wakeUpInterval()).isEqualTo(Duration.ofSeconds(2));
					assertThat(scheduler.missedAfter()).isEqualTo(Duration.ofMinutes(2));
					assertThat(scheduler.staleRunAfter()).isEqualTo(Duration.ofHours(2));
					AuthorizationProperties authorizations = started.getBean(AuthorizationProperties.class);
					assertThat(authorizations.refreshMargin()).isEqualTo(Duration.ofMinutes(2));
					assertThat(authorizations.expiryCheckInterval()).isEqualTo(Duration.ofMillis(2));
				});
	}

	@Test
	void zeroFailsStartup() {
		for (String key : new String[] { "harvester.first-admin.startup-timeout-minutes",
				"harvester.connect.link-lifetime-hours", "harvester.purge.check-interval-millis",
				"harvester.alerts.check-interval-millis", "harvester.alerts.purge-overdue-after-hours",
				"harvester.alerts.purge-running-too-long-after-hours", "harvester.scheduler.wake-up-interval-seconds",
				"harvester.scheduler.missed-after-minutes", "harvester.scheduler.stale-run-after-hours",
				"harvester.authorizations.refresh-margin-minutes",
				"harvester.authorizations.expiry-check-interval-millis" }) {
			context.withPropertyValues(key + "=0").run(started -> assertThat(started).as(key).hasFailed());
		}
	}

	private static PropertySource<?> shared() {
		try {
			return new YamlPropertySourceLoader().load("application.yml", new ClassPathResource("application.yml"))
					.getFirst();
		}
		catch (IOException failure) {
			throw new IllegalStateException(failure);
		}
	}

	@Configuration(proxyBeanMethods = false)
	@EnableConfigurationProperties({ FirstAdminProperties.class, ConnectProperties.class, PurgeProperties.class,
			AlertProperties.class, SchedulerProperties.class, AuthorizationProperties.class })
	static class PropertiesOnly {
	}
}
