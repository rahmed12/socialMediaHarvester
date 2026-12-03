package com.harvester.socialmediaharvester.model;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

class SecretTest {

	private static final String VALUE = "a-secret-value";

	@Test
	void printsAsMaskWherever() {
		Secret secret = new Secret(VALUE);

		assertThat(secret.toString()).isEqualTo("****");
		assertThat(("password=" + secret).contains(VALUE)).isFalse();
		assertThat(JsonMapper.builder().build().writeValueAsString(secret)).isEqualTo("\"****\"");
	}

	@Test
	void revealsItsValueOnlyWhenAsked() {
		assertThat(VALUE.equals(new Secret(VALUE).reveal())).isTrue();
	}
}
