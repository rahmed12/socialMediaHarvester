package com.harvester.socialmediaharvester.platform.facebook;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** Binds Facebook's settings inside its own plug-in package, so the core's config never names Facebook. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({ FacebookSettings.class, FacebookLoginSettings.class, FacebookSchedulingSettings.class,
		FacebookRetentionSettings.class })
public class FacebookConfig {
}
