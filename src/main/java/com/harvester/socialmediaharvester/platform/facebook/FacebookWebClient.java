package com.harvester.socialmediaharvester.platform.facebook;

import org.springframework.web.reactive.function.client.WebClient;

/**
 * Facebook's {@code WebClient}, built by {@link FacebookConfig} with Facebook's {@code calls.timeout}, so no call
 * made with it can wait longer.
 *
 * @param graphApi the Graph API at {@code harvester.platforms.facebook.base-url}, without the version
 */
public record FacebookWebClient(WebClient graphApi) {
}
