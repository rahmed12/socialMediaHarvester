package com.harvester.socialmediaharvester.model;

import java.util.Arrays;
import java.util.List;

/**
 * What a screen or button needs, and the lowest {@link Role} allowed it: the API checks that role, and {@code /api/me}
 * names the permissions a user has, so the frontend shows only what they may use (ADR 0016).
 */
public enum Permission {
	/** Look at Brands, Handles, Posts, their charts and Authorizations. */
	READ_DATA(Role.VIEWER),
	/** See and acknowledge Alerts; Viewers don't (#43). */
	WORK_ALERTS(Role.OPERATOR),
	/** See each Platform's Rate Limit use. */
	SEE_RATE_LIMITS(Role.OPERATOR),
	/** See the Collection Runs of every Handle. */
	SEE_COLLECTION_RUNS(Role.OPERATOR),
	/** Start Manual Runs and restart Stopped Handles. */
	START_RUNS(Role.OPERATOR),
	/** Add, rename and remove Brands and Handles, and change Collection Schedules and Tracking Windows. */
	MANAGE_BRANDS_AND_HANDLES(Role.ADMIN),
	/** Disconnect and reactivate Authorizations, and create and cancel Connect Links. */
	MANAGE_AUTHORIZATIONS(Role.ADMIN),
	/** See the Deletion Log and request Whole-Platform purges. */
	MANAGE_PURGES(Role.ADMIN),
	/** Create user accounts and change their roles and passwords. */
	MANAGE_USERS(Role.ADMIN),
	/** See a Post's latest Raw Payload (#33). */
	SEE_RAW_PAYLOADS(Role.ADMIN),
	/** Use the actuator endpoints beyond health. */
	USE_ACTUATOR(Role.ADMIN);

	private final Role role;

	Permission(Role role) {
		this.role = role;
	}

	/** The lowest role allowed this; every role after it is allowed it too. */
	public Role role() {
		return role;
	}

	/** The permissions this role has, in declaration order. */
	public static List<Permission> of(Role role) {
		return Arrays.stream(values()).filter(permission -> role.includedRoles().contains(permission.role)).toList();
	}
}
