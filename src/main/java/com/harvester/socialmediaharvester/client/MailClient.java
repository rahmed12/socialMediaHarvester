package com.harvester.socialmediaharvester.client;

import java.util.List;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

import com.harvester.socialmediaharvester.config.AlertProperties;
import com.harvester.socialmediaharvester.exception.MailNotConfiguredException;

import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/**
 * Sends plain-text emails through the SMTP server Spring Boot sets up from {@code spring.mail.*}. Without one, a
 * send fails with {@link MailNotConfiguredException}.
 */
@Component
public class MailClient {

	private final ObjectProvider<JavaMailSender> senders;
	private final AlertProperties settings;

	public MailClient(ObjectProvider<JavaMailSender> senders, AlertProperties settings) {
		this.senders = senders;
		this.settings = settings;
	}

	public Mono<Void> send(List<String> to, String subject, String text) {
		// SMTP is a blocking protocol in JavaMail.
		return Mono.fromRunnable(() -> sendNow(to, subject, text))
				.subscribeOn(Schedulers.boundedElastic())
				.then();
	}

	private void sendNow(List<String> to, String subject, String text) {
		JavaMailSender sender = senders.getIfAvailable();
		if (sender == null) {
			throw new MailNotConfiguredException();
		}
		SimpleMailMessage message = new SimpleMailMessage();
		message.setFrom(settings.mailFrom());
		message.setTo(to.toArray(String[]::new));
		message.setSubject(subject);
		message.setText(text);
		sender.send(message);
	}
}
