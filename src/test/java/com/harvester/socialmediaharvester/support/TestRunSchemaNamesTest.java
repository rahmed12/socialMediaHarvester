package com.harvester.socialmediaharvester.support;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.harvester.socialmediaharvester.config.TestRunSchemaName;

class TestRunSchemaNamesTest {

	@Test
	void aGeneratedNameIsOneTheCleanGuardRecognises() {
		String generated = TestRunSchemaNames.random().value();

		assertThat(TestRunSchemaName.parse(generated)).isPresent();
	}

	@Test
	void twoGeneratedNamesDiffer() {
		assertThat(TestRunSchemaNames.random()).isNotEqualTo(TestRunSchemaNames.random());
	}
}
