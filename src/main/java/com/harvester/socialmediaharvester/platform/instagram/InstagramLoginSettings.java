package com.harvester.socialmediaharvester.platform.instagram;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import com.harvester.socialmediaharvester.client.MetaLogin;

import jakarta.validation.constraints.NotBlank;

/**
 * Connect Instagram, the Platform Login (Facebook Login for Business), in {@code platforms/instagram.yml}. The Meta
 * app is needed only once an owner connects, so the shared {@link MetaLogin} checks it is present and names the
 * variables when it is not; the app secret is {@link InstagramSettings#appSecret()}.
 *
 * @param appId the Meta app id, from {@value MetaLogin#APP_ID_VARIABLE}; not a secret
 * @param configId the Facebook Login for Business configuration, which then decides the permissions asked for, from
 *        {@value #CONFIG_ID_VARIABLE}, else the one both Meta logins share, {@value MetaLogin#SHARED_CONFIG_ID_VARIABLE};
 *        blank to ask for the permissions by name
 * @param consentPageUrl Meta's login dialog, where the owner signs in and grants permissions
 */
@ConfigurationProperties(InstagramLoginSettings.PREFIX)
@Validated
public record InstagramLoginSettings(String appId, String configId, @NotBlank String consentPageUrl) {

	public static final String PREFIX = InstagramSettings.PREFIX + ".login";

	static final String CONFIG_ID_VARIABLE = "INSTAGRAM_LOGIN_CONFIG_ID";
}
