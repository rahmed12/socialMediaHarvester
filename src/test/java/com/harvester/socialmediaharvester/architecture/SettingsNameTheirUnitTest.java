package com.harvester.socialmediaharvester.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.EvaluationResult;

/** The rule that settings name their unit really fails on a Duration or DataSize, however deep it sits. */
class SettingsNameTheirUnitTest {

	@ConfigurationProperties(SettingsWithADuration.PREFIX)
	record SettingsWithADuration(Duration timeout) {

		public static final String PREFIX = "sample";
	}

	@ConfigurationProperties(SettingsWithANestedDataSize.PREFIX)
	record SettingsWithANestedDataSize(List<Calls> calls) {

		public static final String PREFIX = "sample";

		record Calls(int retries, DataSize maxBody) {
		}
	}

	@ConfigurationProperties(SettingsNamingTheirUnit.PREFIX)
	record SettingsNamingTheirUnit(int timeoutSeconds, Calls calls) {

		public static final String PREFIX = "sample";

		record Calls(int retries, int maxBodyKilobytes) {
		}
	}

	@Test
	void aDurationComponentFailsNamingTheRecordAndComponent() {
		EvaluationResult result = evaluate(SettingsWithADuration.class);

		assertThat(result.hasViolation()).isTrue();
		assertThat(result.getFailureReport().toString())
				.contains("SettingsWithADuration.timeout")
				.contains("number with the unit in its name, such as timeoutMillis");
	}

	@Test
	void aDataSizeInARecordReachedThroughAListFailsNamingThatRecord() {
		EvaluationResult result = evaluate(SettingsWithANestedDataSize.class);

		assertThat(result.hasViolation()).isTrue();
		assertThat(result.getFailureReport().toString()).contains("Calls.maxBody")
				.contains("such as maxBodyBytes");
	}

	@Test
	void numbersWithTheirUnitInTheirNamePass() {
		assertThat(evaluate(SettingsNamingTheirUnit.class).hasViolation()).isFalse();
	}

	private static EvaluationResult evaluate(Class<?> settings) {
		JavaClasses classes = new ClassFileImporter().importClasses(settings);
		return GenericCodingRules.settingsNameTheirUnit.evaluate(classes);
	}
}
