package com.harvester.socialmediaharvester.dto;

import java.time.Instant;

import com.harvester.socialmediaharvester.model.ConnectLinkState;

/** A Connect Link with its Brand; {@code path} is the address to send the account owner. */
public record ConnectLinkResponse(long id, long brandId, String brandName, String path, Instant createdAt,
		Instant expiresAt, ConnectLinkState state) {
}
