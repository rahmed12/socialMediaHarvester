package com.harvester.socialmediaharvester.dto;

/** The session's CSRF token and the header the React app sends it in with every change. */
public record CsrfTokenResponse(String headerName, String token) {

	@Override
	public String toString() {
		return "CsrfTokenResponse[headerName=" + headerName + ", token=****]";
	}
}
