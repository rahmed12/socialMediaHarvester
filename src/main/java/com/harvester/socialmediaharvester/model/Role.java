package com.harvester.socialmediaharvester.model;

import java.util.Arrays;
import java.util.List;

/** What a member of our team may do; each role can do everything the one before it can. */
public enum Role {
	VIEWER, OPERATOR, ADMIN;

	/** This role and every role before it, since this role can do all they can. */
	public List<Role> includedRoles() {
		return Arrays.stream(values()).filter(other -> other.compareTo(this) <= 0).toList();
	}
}
