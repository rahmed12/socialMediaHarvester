package com.harvester.socialmediaharvester.platform.instagram;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** Binds Instagram's settings inside its own plug-in package, so the core's config never names Instagram. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({ InstagramSettings.class, InstagramLoginSettings.class,
		InstagramSchedulingSettings.class, InstagramRetentionSettings.class })
public class InstagramConfig {
}
