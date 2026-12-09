package com.harvester.socialmediaharvester.platform.facebook;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.reactive.function.client.WebClient;

/**
 * Binds Facebook's settings inside its own plug-in package, so the core's config never names Facebook, and builds
 * Facebook's {@code WebClient} with its {@code calls.timeout}.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({ FacebookSettings.class, FacebookLoginSettings.class, FacebookSchedulingSettings.class,
		FacebookRetentionSettings.class })
public class FacebookConfig {

	@Bean
	FacebookWebClient facebookWebClient(FacebookSettings settings, WebClient.Builder webClients) {
		return new FacebookWebClient(settings.calls().webClientBuilder(webClients).baseUrl(settings.baseUrl()).build());
	}
}
