package com.harvester.socialmediaharvester.dto;

import java.util.List;

/** After the Platform Login: who signed in, and the accounts they may tick to connect. */
public record GrantableAccountsResponse(String platformName, String grantedBy,
		List<GrantableAccountResponse> accounts) {

	public record GrantableAccountResponse(String accountId, String name) {
	}
}
