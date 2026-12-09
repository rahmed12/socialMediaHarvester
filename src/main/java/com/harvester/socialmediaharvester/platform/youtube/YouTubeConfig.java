package com.harvester.socialmediaharvester.platform.youtube;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.reactive.function.client.WebClient;

import com.harvester.socialmediaharvester.client.PlatformCalls;

/**
 * Binds YouTube's settings inside its own plug-in package, so the core's config never names YouTube, and builds
 * YouTube's {@code WebClient}s with its {@code calls.timeout}.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({ YouTubeSettings.class, YouTubeLoginSettings.class,
		YouTubeSchedulingSettings.class, YouTubeAnalyticsSettings.class, YouTubeRetentionSettings.class })
public class YouTubeConfig {

	/** Every YouTube API, the Analytics API included, has the Data API's {@code calls} settings. */
	@Bean
	YouTubeWebClients youTubeWebClients(YouTubeSettings settings, YouTubeAnalyticsSettings analyticsSettings,
			WebClient.Builder webClients) {
		PlatformCalls calls = settings.calls();
		return new YouTubeWebClients(calls.webClientBuilder(webClients).baseUrl(settings.baseUrl()).build(),
				calls.webClientBuilder(webClients).baseUrl(analyticsSettings.baseUrl()).build(),
				calls.webClientBuilder(webClients).build());
	}
}
