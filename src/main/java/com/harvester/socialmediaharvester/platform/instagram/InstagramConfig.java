package com.harvester.socialmediaharvester.platform.instagram;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.reactive.function.client.WebClient;

/** Binds Instagram's settings and builds its {@code WebClient} in its plug-in package, so the core never names it. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({ InstagramSettings.class, InstagramLoginSettings.class,
		InstagramSchedulingSettings.class, InstagramRetentionSettings.class })
public class InstagramConfig {

	@Bean
	InstagramWebClient instagramWebClient(InstagramSettings settings, WebClient.Builder webClients) {
		return new InstagramWebClient(
				settings.calls().webClientBuilder(webClients).baseUrl(settings.baseUrl()).build());
	}
}
