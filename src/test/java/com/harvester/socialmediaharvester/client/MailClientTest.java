package com.harvester.socialmediaharvester.client;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mail.javamail.JavaMailSender;

import com.harvester.socialmediaharvester.config.AlertProperties;
import com.harvester.socialmediaharvester.exception.MailNotConfiguredException;

import reactor.test.StepVerifier;

/** Without an SMTP server set up, an email fails with a message naming the variable to set. */
class MailClientTest {

	@Test
	void anEmailWithoutAnSmtpServerFailsNamingTheVariableToSet() {
		MailClient mail = new MailClient(new StaticListableBeanFactory().getBeanProvider(JavaMailSender.class),
				new AlertProperties(Duration.ofMinutes(1), false, Duration.ofHours(1), Duration.ofHours(6), 100,
						"harvester@harvester.test", 2, 14));

		StepVerifier.create(mail.send(List.of("admin@harvester.test"), "Subject", "Text"))
				.expectErrorSatisfies(failure -> assertThat(failure)
						.isInstanceOf(MailNotConfiguredException.class)
						.hasMessageContaining("SPRING_MAIL_HOST"))
				.verify();
	}
}
