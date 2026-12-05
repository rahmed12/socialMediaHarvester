package com.harvester.socialmediaharvester.platform.youtube;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import com.harvester.socialmediaharvester.model.Secret;

import jakarta.validation.constraints.NotBlank;

/**
 * YouTube's Platform Login (Google OAuth), in {@code platforms/youtube.yml}. The OAuth client is needed only once
 * an owner connects, so {@link YouTubeLogin} checks it is present and names the variables when it is not.
 *
 * @param clientId the OAuth client id, from {@value #CLIENT_ID_VARIABLE}; not a secret, so a plain String with a
 *        default in {@code platforms/youtube.yml}
 * @param clientSecret the OAuth client secret, from {@value #CLIENT_SECRET_VARIABLE}
 * @param consentPageUrl Google's consent page, where the owner signs in and grants permissions
 * @param tokenUrl Google's token endpoint, where the code the owner comes back with becomes tokens
 * @param userInfoUrl Google's OpenID Connect user info endpoint: who granted the Authorization
 * @param revokeUrl Google's revocation endpoint, where a Revoked Authorization's grant is withdrawn
 */
@ConfigurationProperties(YouTubeLoginSettings.PREFIX)
@Validated
public record YouTubeLoginSettings(String clientId, Secret clientSecret, @NotBlank String consentPageUrl,
		@NotBlank String tokenUrl, @NotBlank String userInfoUrl, @NotBlank String revokeUrl) {

	public static final String PREFIX = YouTubeSettings.PREFIX + ".login";

	static final String CLIENT_ID_VARIABLE = "GOOGLE_OAUTH_CLIENT_ID";
	static final String CLIENT_SECRET_VARIABLE = "PLATFORM_SEC_YT_CLIENT_SECRET";

	boolean hasClient() {
		return clientId != null && !clientId.isBlank() && clientSecret != null && clientSecret.reveal() != null
				&& !clientSecret.reveal().isBlank();
	}
}
