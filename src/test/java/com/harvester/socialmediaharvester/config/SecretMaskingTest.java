package com.harvester.socialmediaharvester.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

import com.harvester.socialmediaharvester.platform.facebook.FacebookSettings;
import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.SignIn;

/**
 * Actuator {@code env} and {@code configprops} show secrets and email addresses as {@code ****} and everything else as
 * it is.
 */
@AppTest
@TestPropertySource(properties = {
		SecretMaskingTest.PLATFORM_SECRET_VARIABLE + "=" + SecretMaskingTest.PLATFORM_SECRET,
		"harvester.masking-example.client=${" + SecretMaskingTest.PLATFORM_SECRET_VARIABLE + "}",
		"harvester.masking-example.webhook-url=https://example.test/hook?k=${"
				+ SecretMaskingTest.PLATFORM_SECRET_VARIABLE + "}",
		"harvester.masking-example.api-token=a-plain-token-value",
		"harvester.masking-example.client-secret=a-plain-secret-value",
		"harvester.masking-example.signing-key=a-plain-key-value",
		"SPRING_MAIL_PASSWORD=" + SecretMaskingTest.MAIL_PASSWORD,
		"spring.mail.password=${SPRING_MAIL_PASSWORD}",
		"HARVESTER_FIRST_ADMIN_EMAIL=" + SecretMaskingTest.FIRST_ADMIN_EMAIL,
		"harvester.masking-example.shown=nothing-secret-here" })
class SecretMaskingTest {

	static final String PLATFORM_SECRET_VARIABLE = "PLATFORM_SEC_MASKING_EXAMPLE";
	static final String PLATFORM_SECRET = "platform-secret-for-masking-test";
	static final String MAIL_PASSWORD = "smtp-password-for-masking-test";
	static final String FIRST_ADMIN_EMAIL = "first.admin@harvester.test";

	private static final String MASK = "****";

	@Autowired
	SignIn signIn;

	@Autowired
	Environment environment;

	@Autowired
	FacebookSettings facebook;

	@ParameterizedTest
	@ValueSource(strings = { PLATFORM_SECRET_VARIABLE, "harvester.masking-example.client",
			"harvester.masking-example.webhook-url", "harvester.masking-example.api-token",
			"harvester.masking-example.client-secret", "harvester.masking-example.signing-key",
			"DB_PASSWORD_HARVEST_TEST", DatabaseProperties.PREFIX + ".password", "SPRING_MAIL_PASSWORD",
			"spring.mail.password", "HARVESTER_FIRST_ADMIN_EMAIL", FirstAdminProperties.PREFIX + ".email" })
	void envShowsSecretsMasked(String key) {
		admin().get().uri("/actuator/env/{key}", key).exchange()
				.expectStatus().isOk()
				// Compared as a boolean, so a failure never prints the secret.
				.expectBody().jsonPath("$.property.value")
				.value(value -> assertThat(MASK.equals(value)).as(key + " is masked").isTrue());
	}

	@Test
	void envShowsOtherValues() {
		admin().get().uri("/actuator/env/{key}", "harvester.masking-example.shown").exchange()
				.expectStatus().isOk()
				.expectBody().jsonPath("$.property.value").isEqualTo("nothing-secret-here");
	}

	@ParameterizedTest
	@ValueSource(strings = { "/actuator/env", "/actuator/configprops" })
	void noSecretValueAppearsAnywhere(String path) {
		String body = admin().get().uri(path).exchange()
				.expectStatus().isOk()
				.expectBody(String.class).returnResult().getResponseBody();

		assertThat(body.contains(PLATFORM_SECRET)).as("the PLATFORM_SEC_ value appears").isFalse();
		assertThat(body.contains(environment.getProperty("DB_PASSWORD_HARVEST_TEST")))
				.as("the database password appears").isFalse();
		assertThat(body.contains(MAIL_PASSWORD)).as("the SMTP password appears").isFalse();
		assertThat(body.contains("a-plain-token-value")).as("a value under a token key appears").isFalse();
		assertThat(body.contains(facebook.systemUserToken().reveal())).as("Facebook's System User token appears")
				.isFalse();
		assertThat(body.contains(facebook.appSecret().reveal())).as("the Meta app secret appears").isFalse();
		assertThat(body.contains(FIRST_ADMIN_EMAIL)).as("the first Admin's email appears").isFalse();
	}

	@Test
	void configpropsShowsTheDatabasePasswordMaskedAndTheRestAsItIs() {
		admin().get().uri("/actuator/configprops/{prefix}", DatabaseProperties.PREFIX).exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.contexts.*.beans.*.properties.password")
				.value(passwords -> assertThat(List.of(MASK).equals(passwords)).as("password is masked").isTrue())
				.jsonPath("$.contexts.*.beans.*.properties.name")
				.value(names -> assertThat(names).isEqualTo(List.of("harvester_test")));
	}

	private WebTestClient admin() {
		return signIn.asFirstAdmin();
	}
}
