package com.harvester.socialmediaharvester.platform.youtube;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** Binds YouTube's settings inside its own plug-in package, so the core's config never names YouTube. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({ YouTubeSettings.class, YouTubeLoginSettings.class,
		YouTubeSchedulingSettings.class, YouTubeAnalyticsSettings.class, YouTubeRetentionSettings.class })
public class YouTubeConfig {
}
