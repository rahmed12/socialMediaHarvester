package com.harvester.socialmediaharvester.model;

import java.util.List;

/** The Handles an owner's pick authorized on a Platform, by account name; empty when they picked nothing. */
public record AuthorizedHandles(String platformName, List<String> accountNames) {

	public AuthorizedHandles {
		accountNames = List.copyOf(accountNames);
	}
}
