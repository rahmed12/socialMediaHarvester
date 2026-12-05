package com.harvester.socialmediaharvester.platform.instagram;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

import com.harvester.socialmediaharvester.model.Secret;

/**
 * Instagram's two System User tokens, as {@code platforms/instagram.yml} reads them, each from its own variable, and
 * the order Business Discovery tries them in.
 * Compared with booleans only, so a failure never prints a token.
 */
class InstagramSettingsTest {

	private static final String SETTINGS_FILE = "platforms/instagram.yml";

	private static final String OWN = "PLATFORM_SEC_INSTA_SYSTEM_USER_TOKEN";

	private static final String FACEBOOK = "PLATFORM_SEC_FB_SYSTEM_USER_TOKEN";

	@Test
	void eachTokenIsBoundFromItsOwnVariable() {
		Map<String, Object> both = Map.of(OWN, "own-token", FACEBOOK, "facebook-token");

		assertThat("own-token".equals(token("system-user-token", both).reveal())).as("Instagram's own token").isTrue();
		assertThat("facebook-token".equals(token("facebook-system-user-token", both).reveal()))
				.as("Facebook's token").isTrue();
	}

	@Test
	void instagramsOwnTokenIsNotFilledInFromFacebooksVariable() {
		Secret own = token("system-user-token", Map.of(FACEBOOK, "facebook-token"));

		assertThat(isBlank(own)).as("Instagram's own token is unset").isTrue();
	}

	@Test
	void withNeitherSetThereIsNoToken() {
		assertThat(isBlank(token("system-user-token", Map.of()))).as("no own token").isTrue();
		assertThat(isBlank(token("facebook-system-user-token", Map.of()))).as("no Facebook token").isTrue();
	}

	@Test
	void businessDiscoveryTriesInstagramsOwnTokenThenFacebooksLeavingOutAnyUnset() {
		List<Secret> both = InstagramHarvesterContractTest.settingsFor("http://stub", "own-token", "facebook-token")
				.systemUserTokens();
		List<Secret> facebookOnly = InstagramHarvesterContractTest.settingsFor("http://stub", "", "facebook-token")
				.systemUserTokens();

		assertThat(both.equals(List.of(new Secret("own-token"), new Secret("facebook-token")))).as("own first")
				.isTrue();
		assertThat(facebookOnly.equals(List.of(new Secret("facebook-token")))).as("Facebook's only").isTrue();
	}

	@Test
	void failuresNameBothVariables() {
		assertThat(OWN.equals(InstagramSettings.SYSTEM_USER_TOKEN_VARIABLE)).as("own variable").isTrue();
		assertThat(InstagramSettings.SYSTEM_USER_TOKEN_VARIABLES.contains(OWN)
				&& InstagramSettings.SYSTEM_USER_TOKEN_VARIABLES.contains(FACEBOOK)).as("both named").isTrue();
	}

	private static boolean isBlank(Secret token) {
		return token == null || token.reveal() == null || token.reveal().isBlank();
	}

	/** The setting bound from the settings file with these variables, and no others, in the environment. */
	private static Secret token(String setting, Map<String, Object> variables) {
		StandardEnvironment environment = new StandardEnvironment();
		environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
		environment.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
		environment.getPropertySources().addFirst(new MapPropertySource("variables", variables));
		try {
			for (PropertySource<?> source : new YamlPropertySourceLoader().load(SETTINGS_FILE,
					new ClassPathResource(SETTINGS_FILE))) {
				environment.getPropertySources().addLast(source);
			}
		}
		catch (IOException failure) {
			throw new IllegalStateException("Could not read " + SETTINGS_FILE, failure);
		}
		return Binder.get(environment).bind(InstagramSettings.PREFIX + "." + setting, Secret.class)
				.orElse(null);
	}
}
