package com.harvester.socialmediaharvester.model;

/**
 * What an alert is about. Each kind is raised by one alert rule; a new kind needs its rule and a new migration
 * re-creating {@code alert_kind_check}.
 */
public enum AlertKind {
	FAILED_RUN("a Collection Run failed", AlertLevel.YELLOW),
	STOPPED_HANDLE("a Handle was stopped", AlertLevel.RED),
	STALE_HANDLE("a Handle is stale", AlertLevel.YELLOW),
	RATE_LIMIT_PRESSURE("Rate Limit pressure", AlertLevel.YELLOW),
	PURGE_FAILED("the daily purge failed", AlertLevel.RED),
	PURGE_MISSED("the daily purge didn't run", AlertLevel.RED),
	EXPIRED_AUTHORIZATION("an Authorization is Expired", AlertLevel.RED);

	private final String title;
	private final AlertLevel level;

	AlertKind(String title, AlertLevel level) {
		this.title = title;
		this.level = level;
	}

	/** What happened, in a few words, as an email subject. */
	public String title() {
		return title;
	}

	public AlertLevel level() {
		return level;
	}
}
