package com.harvester.socialmediaharvester.support;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.harvester.socialmediaharvester.config.TestRunSchemaName;

class RandomTestRunSchemaNameTest {

	@Test
	void aGeneratedNameIsOneTheCleanGuardRecognises() {
		String generated = RandomTestRunSchemaName.next().value();

		assertThat(TestRunSchemaName.parse(generated)).isPresent();
	}

	@Test
	void twoGeneratedNamesDiffer() {
		assertThat(RandomTestRunSchemaName.next()).isNotEqualTo(RandomTestRunSchemaName.next());
	}
}
