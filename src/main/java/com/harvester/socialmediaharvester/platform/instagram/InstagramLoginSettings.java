package com.harvester.socialmediaharvester.platform.instagram;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import com.harvester.socialmediaharvester.client.MetaLogin;

import jakarta.validation.constraints.NotBlank;

/**
 * Connect Instagram's settings in {@code platforms/instagram.yml}; the Meta app is needed only once an owner connects,
 * so {@link MetaLogin} checks for it then. The app secret is {@link InstagramSettings#appSecret()}.
 *
 * @param appId the Meta app id, from {@value MetaLogin#APP_ID_VARIABLE}; not a secret
 * @param configId the login configuration, from {@value #CONFIG_ID_VARIABLE} else the shared one; blank asks by name
 * @param consentPageUrl Meta's login dialog, where the owner signs in and grants permissions
 */
@ConfigurationProperties(InstagramLoginSettings.PREFIX)
@Validated
public record InstagramLoginSettings(String appId, String configId, @NotBlank String consentPageUrl) {

	public static final String PREFIX = InstagramSettings.PREFIX + ".login";

	static final String CONFIG_ID_VARIABLE = "META_INSTA_CONFIG_ID";
}
