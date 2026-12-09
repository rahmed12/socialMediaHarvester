package com.harvester.socialmediaharvester.platform.youtube;

import org.springframework.web.reactive.function.client.WebClient;

/**
 * YouTube's {@code WebClient}s, each built by {@link YouTubeConfig} with YouTube's {@code calls.timeout}, so no call
 * made with them can wait longer.
 *
 * @param dataApi the Data API v3, at {@code harvester.platforms.youtube.base-url}
 * @param analyticsApi the Analytics API v2, at {@code harvester.platforms.youtube.analytics.base-url}
 * @param google Google's OAuth endpoints, which have full URLs of their own
 */
public record YouTubeWebClients(WebClient dataApi, WebClient analyticsApi, WebClient google) {
}
