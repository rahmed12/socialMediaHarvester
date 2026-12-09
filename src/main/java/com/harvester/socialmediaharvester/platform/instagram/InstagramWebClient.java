package com.harvester.socialmediaharvester.platform.instagram;

import org.springframework.web.reactive.function.client.WebClient;

/**
 * Instagram's {@code WebClient}, built by {@link InstagramConfig} with Instagram's {@code calls.timeout}, so no call
 * made with it can wait longer.
 *
 * @param graphApi the Graph API at {@code harvester.platforms.instagram.base-url}, without the version
 */
public record InstagramWebClient(WebClient graphApi) {
}
