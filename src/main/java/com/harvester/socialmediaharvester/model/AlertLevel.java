package com.harvester.socialmediaharvester.model;

/**
 * How urgent an alert is; each {@link AlertKind} names its level, which is not stored. Declared most urgent first:
 * alerts that aren't closed are listed in this order.
 */
public enum AlertLevel {
	/** Urgent: every Admin also gets an email. */
	RED(true),
	/** Look when you can: shown on the Alerts page only. */
	YELLOW(false);

	private final boolean emailsAdmins;

	AlertLevel(boolean emailsAdmins) {
		this.emailsAdmins = emailsAdmins;
	}

	/** Whether every Admin also gets an email when an alert of this level is raised. */
	public boolean emailsAdmins() {
		return emailsAdmins;
	}
}
