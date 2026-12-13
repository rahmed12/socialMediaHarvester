package com.harvester.socialmediaharvester.platform.youtube;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.validation.BindValidationException;
import org.springframework.boot.context.properties.bind.validation.ValidationBindHandler;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

/** YouTube's retention settings: startup refuses any that would miss YouTube's 30-day deletion deadline. */
class YouTubeRetentionSettingsTest {

	private static final String PREFIX = YouTubeRetentionSettings.PREFIX;

	@Test
	void theSettingsInYouTubeYmlKeepTheDeadline() {
		YouTubeRetentionSettings settings = bind(Map.of());

		assertThat(settings.plainHandleDays()).isEqualTo(30);
	}

	@Test
	void aPlainHandleRetentionOver30DaysIsRefused() {
		assertThatThrownBy(() -> bind(Map.of(PREFIX + ".plain-handle-days", "31")))
				.cause().isInstanceOf(BindValidationException.class)
				.hasMessageContaining("plainHandleDays")
				.hasMessageContaining("30-day");
	}

	@Test
	void aRetentionRefreshOf30DaysIsRefused() {
		assertThatThrownBy(() -> bind(Map.of(PREFIX + ".retention-refresh-days", "30")))
				.cause().isInstanceOf(BindValidationException.class)
				.hasMessageContaining("retentionRefreshDays")
				.hasMessageContaining("30-day");
	}

	@Test
	void anExpiredRevokedWaitThatThePurgeDelayTakesPastThePlainHandleRetentionIsRefused() {
		assertThatThrownBy(() -> bind(Map.of(PREFIX + ".expired-revoked-days", "20",
				PREFIX + ".plain-handle-days", "20")))
				.cause().isInstanceOf(BindValidationException.class)
				.hasMessageContaining("expired-revoked-days")
				.hasMessageContaining("plain-handle-days")
				.hasMessageContaining("30-day");
	}

	@Test
	void anExpiredRevokedWaitOneDayUnderThePlainHandleRetentionIsAllowed() {
		YouTubeRetentionSettings settings = bind(Map.of(PREFIX + ".expired-revoked-days", "29"));

		assertThat(settings.expiredRevokedDays()).isEqualTo(29);
	}

	/** Binds and validates as startup does, with {@code platforms/youtube.yml}'s values unless overridden. */
	private static YouTubeRetentionSettings bind(Map<String, String> overrides) {
		Map<String, String> settings = new HashMap<>(Map.of(PREFIX + ".raw-payload-days", "30",
				PREFIX + ".normalized-data-days", "730", PREFIX + ".expired-revoked-days", "21",
				PREFIX + ".plain-handle-days", "30", PREFIX + ".retention-refresh-days", "25"));
		settings.putAll(overrides);
		Binder binder = new Binder(List.of(new MapConfigurationPropertySource(settings)));
		try (LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean()) {
			validator.afterPropertiesSet();
			Bindable<YouTubeRetentionSettings> target = Bindable.of(YouTubeRetentionSettings.class);
			return binder.bind(PREFIX, target, new ValidationBindHandler(validator)).get();
		}
	}
}
