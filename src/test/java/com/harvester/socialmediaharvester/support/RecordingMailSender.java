package com.harvester.socialmediaharvester.support;

import java.util.ArrayList;
import java.util.List;

import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSenderImpl;

/**
 * Stands in for the SMTP server in app tests: keeps every simple email instead of sending it, or refuses them while
 * {@link #refuseEmails(boolean)} is on. {@link HarnessReset} empties it before each test.
 */
public class RecordingMailSender extends JavaMailSenderImpl {

	private final List<SimpleMailMessage> sent = new ArrayList<>();
	private boolean refusing;

	@Override
	public synchronized void send(SimpleMailMessage... messages) {
		if (refusing) {
			throw new MailSendException("The test mail server refuses emails");
		}
		sent.addAll(List.of(messages));
	}

	public synchronized List<SimpleMailMessage> sent() {
		return List.copyOf(sent);
	}

	public synchronized void refuseEmails(boolean refuse) {
		refusing = refuse;
	}

	synchronized void reset() {
		sent.clear();
		refusing = false;
	}
}
