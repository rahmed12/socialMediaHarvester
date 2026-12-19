package com.harvester.socialmediaharvester.support;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.harvester.socialmediaharvester.platform.youtube.YouTubeSettings;

/** Which of this JVM's environment variables the app from its jar never inherits. */
class AppFromJarTest {

	@Test
	void aPlatformSettingInAnyOfSpringsRelaxedFormsIsNotInherited() {
		String baseUrl = YouTubeSettings.PREFIX + ".base-url";

		assertThat(AppFromJar.overridesTheTestProfile(baseUrl)).isTrue();
		assertThat(AppFromJar.overridesTheTestProfile(baseUrl.replace('.', '_'))).isTrue();
		assertThat(AppFromJar.overridesTheTestProfile("HARVESTER_PLATFORMS_YOUTUBE_BASE_URL")).isTrue();
	}

	@ParameterizedTest
	@ValueSource(strings = { "SPRING_APPLICATION_JSON", "SPRING_CONFIG_LOCATION",
			"SPRING_CONFIG_ADDITIONAL_LOCATION", "SPRING_CONFIG_IMPORT", "SPRING_PROFILES_ACTIVE",
			"SPRING_PROFILES_INCLUDE", "spring.application.json", "JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS",
			"_JAVA_OPTIONS", "LOADER_PATH", "PORT" })
	void aVariableThatCouldWinOverTheTestProfileIsNotInherited(String variable) {
		assertThat(AppFromJar.overridesTheTestProfile(variable)).isTrue();
	}

	@ParameterizedTest
	@ValueSource(strings = { "PATH", "HOME", "JAVA_HOME", "LANG", "TZ", "SPRINGBOARD", "HARVESTERS" })
	void anyOtherVariableIsInherited(String variable) {
		assertThat(AppFromJar.overridesTheTestProfile(variable)).isFalse();
	}
}
