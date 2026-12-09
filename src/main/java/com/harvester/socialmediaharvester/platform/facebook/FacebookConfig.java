package com.harvester.socialmediaharvester.platform.facebook;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.reactive.function.client.WebClient;

/** Binds Facebook's settings and builds its {@code WebClient} in its plug-in package, so the core never names it. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({ FacebookSettings.class, FacebookLoginSettings.class, FacebookSchedulingSettings.class,
		FacebookRetentionSettings.class })
public class FacebookConfig {

	@Bean
	FacebookWebClient facebookWebClient(FacebookSettings settings, WebClient.Builder webClients) {
		return new FacebookWebClient(settings.calls().webClientBuilder(webClients).baseUrl(settings.baseUrl()).build());
	}
}
