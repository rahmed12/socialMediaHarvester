package com.harvester.socialmediaharvester.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

/** The app's time settings carry their unit in their name, keep their defaults, and refuse zero. */
class AppTimeSettingsTest {

	private static final String STARTUP_TIMEOUT = FirstAdminProperties.PREFIX + ".startup-timeout-minutes";
	private static final String LINK_LIFETIME = ConnectProperties.PREFIX + ".link-lifetime-hours";
	private static final String PURGE_CHECK = PurgeProperties.PREFIX + ".check-interval-millis";
	private static final String ALERT_CHECK = AlertProperties.PREFIX + ".check-interval-millis";
	private static final String PURGE_OVERDUE = AlertProperties.PREFIX + ".purge-overdue-after-hours";
	private static final String PURGE_TOO_LONG = AlertProperties.PREFIX + ".purge-running-too-long-after-hours";
	private static final String WAKE_UP = SchedulerProperties.PREFIX + ".wake-up-interval-seconds";
	private static final String MISSED = SchedulerProperties.PREFIX + ".missed-after-minutes";
	private static final String STALE_RUN = SchedulerProperties.PREFIX + ".stale-run-after-hours";
	private static final String REFRESH_MARGIN = AuthorizationProperties.PREFIX + ".refresh-margin-minutes";
	private static final String EXPIRY_CHECK = AuthorizationProperties.PREFIX + ".expiry-check-interval-millis";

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
		context.withPropertyValues(STARTUP_TIMEOUT + "=2", LINK_LIFETIME + "=2", PURGE_CHECK + "=2", ALERT_CHECK + "=3",
				PURGE_OVERDUE + "=2", PURGE_TOO_LONG + "=3", WAKE_UP + "=2", MISSED + "=2", STALE_RUN + "=2",
				REFRESH_MARGIN + "=2", EXPIRY_CHECK + "=2").run(started -> {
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
		List.of(STARTUP_TIMEOUT, LINK_LIFETIME, PURGE_CHECK, ALERT_CHECK, PURGE_OVERDUE, PURGE_TOO_LONG, WAKE_UP,
				MISSED, STALE_RUN, REFRESH_MARGIN, EXPIRY_CHECK)
				.forEach(key -> context.withPropertyValues(key + "=0")
						.run(started -> assertThat(started).as(key).hasFailed()));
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
