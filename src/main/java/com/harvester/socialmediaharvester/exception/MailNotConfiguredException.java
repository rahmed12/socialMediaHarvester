package com.harvester.socialmediaharvester.exception;

/** An email is due but no SMTP server is set up. */
public class MailNotConfiguredException extends RuntimeException {

	public MailNotConfiguredException() {
		super("No SMTP server is set up for emails: set SPRING_MAIL_HOST (and SPRING_MAIL_PORT, SPRING_MAIL_USERNAME, "
				+ "SPRING_MAIL_PASSWORD as the server needs)");
	}
}
