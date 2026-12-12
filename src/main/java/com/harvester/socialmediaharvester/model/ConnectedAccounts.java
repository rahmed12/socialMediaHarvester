package com.harvester.socialmediaharvester.model;

import java.util.List;

/** What an owner's pick connected on a Platform, by account name; empty when they picked nothing. */
public record ConnectedAccounts(String platformName, List<String> accountNames) {

	public ConnectedAccounts {
		accountNames = List.copyOf(accountNames);
	}
}
