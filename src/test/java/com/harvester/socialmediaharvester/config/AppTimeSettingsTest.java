package com.harvester.socialmediaharvester.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.function.Function;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.FieldSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

/** The app's time settings carry their unit in their name, keep their defaults, and refuse a zero that breaks them. */
class AppTimeSettingsTest {

	/**
	 * One time setting: its key, the accessor giving its {@code Duration}, its default and one of its unit.
	 * {@code zeroAllowed} where zero worked before the key named its unit: no first backoff, no refresh margin.
	 */
	record Setting(String key, Function<ApplicationContext, Duration> accessor, Duration byDefault, Duration unit,
			boolean zeroAllowed) {

		@Override
		public String toString() {
			return key;
		}
	}

	static final List<Setting> SETTINGS = List.of(
			refusingZero(FirstAdminProperties.PREFIX + ".startup-timeout-minutes",
					started -> started.getBean(FirstAdminProperties.class).startupTimeout(),
					Duration.ofMinutes(1), Duration.ofMinutes(1)),
			refusingZero(ConnectProperties.PREFIX + ".link-lifetime-hours",
					started -> started.getBean(ConnectProperties.class).linkLifetime(),
					Duration.ofHours(1), Duration.ofHours(1)),
			refusingZero(PurgeProperties.PREFIX + ".check-interval-millis",
					started -> started.getBean(PurgeProperties.class).checkInterval(),
					Duration.ofMinutes(1), Duration.ofMillis(1)),
			refusingZero(AlertProperties.PREFIX + ".check-interval-millis",
					started -> started.getBean(AlertProperties.class).checkInterval(),
					Duration.ofMinutes(1), Duration.ofMillis(1)),
			refusingZero(AlertProperties.PREFIX + ".purge-overdue-after-hours",
					started -> started.getBean(AlertProperties.class).purgeOverdueAfter(),
					Duration.ofHours(1), Duration.ofHours(1)),
			refusingZero(AlertProperties.PREFIX + ".purge-running-too-long-after-hours",
					started -> started.getBean(AlertProperties.class).purgeRunningTooLongAfter(),
					Duration.ofHours(6), Duration.ofHours(1)),
			refusingZero(SchedulerProperties.PREFIX + ".wake-up-interval-seconds",
					started -> started.getBean(SchedulerProperties.class).wakeUpInterval(),
					Duration.ofSeconds(30), Duration.ofSeconds(1)),
			refusingZero(SchedulerProperties.PREFIX + ".missed-after-minutes",
					started -> started.getBean(SchedulerProperties.class).missedAfter(),
					Duration.ofMinutes(10), Duration.ofMinutes(1)),
			refusingZero(SchedulerProperties.PREFIX + ".stale-run-after-hours",
					started -> started.getBean(SchedulerProperties.class).staleRunAfter(),
					Duration.ofHours(6), Duration.ofHours(1)),
			new Setting(AuthorizationProperties.PREFIX + ".refresh-margin-minutes",
					started -> started.getBean(AuthorizationProperties.class).refreshMargin(),
					Duration.ofMinutes(5), Duration.ofMinutes(1), true),
			refusingZero(AuthorizationProperties.PREFIX + ".expiry-check-interval-millis",
					started -> started.getBean(AuthorizationProperties.class).expiryCheckInterval(),
					Duration.ofHours(1), Duration.ofMillis(1)));

	private final ApplicationContextRunner context = new ApplicationContextRunner()
			.withInitializer(started -> started.getEnvironment().getPropertySources().addLast(shared()))
			.withUserConfiguration(PropertiesOnly.class);

	@ParameterizedTest
	@FieldSource("SETTINGS")
	void theDefaultIsTheSameAmountOfTimeAsBefore(Setting setting) {
		context.run(started -> assertThat(setting.accessor().apply(started)).isEqualTo(setting.byDefault()));
	}

	@ParameterizedTest
	@FieldSource("SETTINGS")
	void theKeyNamesItsUnit(Setting setting) {
		context.withPropertyValues(setting.key() + "=2")
				.run(started -> assertThat(setting.accessor().apply(started))
						.isEqualTo(setting.unit().multipliedBy(2)));
	}

	@ParameterizedTest
	@FieldSource("SETTINGS")
	void zeroFailsStartupUnlessItMeansNone(Setting setting) {
		context.withPropertyValues(setting.key() + "=0").run(started -> {
			if (setting.zeroAllowed()) {
				assertThat(started).hasNotFailed();
				assertThat(setting.accessor().apply(started)).isZero();
			}
			else {
				assertThat(started).hasFailed();
			}
		});
	}

	private static Setting refusingZero(String key, Function<ApplicationContext, Duration> accessor,
			Duration byDefault, Duration unit) {
		return new Setting(key, accessor, byDefault, unit, false);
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
