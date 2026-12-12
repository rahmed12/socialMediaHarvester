package com.harvester.socialmediaharvester.dto;

import java.util.List;

/** The accounts the owner ticked; none connects nothing. */
public record ConnectAccountsRequest(List<String> accountIds) {

	public ConnectAccountsRequest {
		accountIds = accountIds == null ? List.of() : List.copyOf(accountIds);
	}
}
