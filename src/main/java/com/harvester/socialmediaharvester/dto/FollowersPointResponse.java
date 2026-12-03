package com.harvester.socialmediaharvester.dto;

import java.time.Instant;

/** One Handle Snapshot on the follower chart; {@code null} is not given. */
public record FollowersPointResponse(Instant observedAt, Long followers, Long postCount) {
}
