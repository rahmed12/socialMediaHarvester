package com.harvester.socialmediaharvester.model;

/**
 * What an alert is about. Each kind is raised by one alert rule; a new kind needs its rule and a new migration
 * re-creating {@code alert_kind_check}.
 */
public enum AlertKind {
	FAILED_RUN("a Collection Run failed", false),
	STOPPED_HANDLE("a Handle was stopped", false),
	STALE_HANDLE("a Handle is stale", false),
	RATE_LIMIT_PRESSURE("Rate Limit pressure", false),
	PURGE_FAILED("the daily purge failed", true),
	PURGE_MISSED("the daily purge didn't run", true),
	EXPIRED_AUTHORIZATION("an Authorization is Expired", false);

	private final String title;
	private final boolean emailsAdmins;

	AlertKind(String title, boolean emailsAdmins) {
		this.title = title;
		this.emailsAdmins = emailsAdmins;
	}

	/** What happened, in a few words, as an email subject. */
	public String title() {
		return title;
	}

	/** Whether every Admin also gets an email when an alert of this kind is raised. */
	public boolean emailsAdmins() {
		return emailsAdmins;
	}
}
