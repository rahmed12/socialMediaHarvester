package com.harvester.socialmediaharvester.platform.instagram;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import com.harvester.socialmediaharvester.client.MetaGraphApi;
import com.harvester.socialmediaharvester.client.PlatformCalls;
import com.harvester.socialmediaharvester.model.NormalizerMapping;
import com.harvester.socialmediaharvester.model.ReportedRateLimit;
import com.harvester.socialmediaharvester.model.Secret;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/**
 * Instagram's settings file, {@code platforms/instagram.yml}, the same in every environment. The System Credential
 * (a System User token, and our professional account, found through the System User's Pages when not set) is needed
 * only once Instagram is asked something, so {@link InstagramGraphApi} checks it is present and names the variables
 * when it is not.
 *
 * @param enabled whether Instagram is switched on
 * @param baseUrl the Meta Graph API base URL, without the version; tests point it at the stub server
 * @param apiVersion the Graph API version every call names, such as {@code v27.0}
 * @param discoveryAccountId the id of our own Instagram professional account, through which Business Discovery
 *        looks up other accounts; not a secret, from {@value #DISCOVERY_ACCOUNT_VARIABLE}; when it is not set, the
 *        one account linked to a Page the System User can see is used (ADR 0004)
 * @param systemUserToken Instagram's own System User token, from {@value #SYSTEM_USER_TOKEN_VARIABLE}; tried first
 * @param facebookSystemUserToken Facebook's System User token, from {@value MetaGraphApi#SYSTEM_USER_TOKEN_VARIABLE};
 *        Business Discovery falls back to it when Instagram's own is missing or Meta rejects it (ADR 0004)
 * @param appSecret the Meta app secret, from {@value #APP_SECRET_VARIABLE}; when set, every call carries the
 *        {@code appsecret_proof} Meta checks the token against
 * @param mediaPageSize how many Posts one Business Discovery call reads; bigger pages take longer, and response
 *        time is what Meta's Rate Limit counts (#17)
 * @param defaultTrackingWindowDays how many days back a Collection Run looks
 * @param normalizer where the Normalizer finds each fixed field in Instagram's Raw Payloads
 * @param calls each Graph API call's timeout and how often a temporary failure is retried
 * @param rateLimit when runs pause on Meta's reported app usage, and for how long after Meta refuses a call
 */
@ConfigurationProperties(InstagramSettings.PREFIX)
@Validated
public record InstagramSettings(boolean enabled, @NotBlank String baseUrl, @NotBlank String apiVersion,
		String discoveryAccountId, Secret systemUserToken, Secret facebookSystemUserToken, Secret appSecret,
		@Positive int mediaPageSize,
		@Positive int defaultTrackingWindowDays, @NotNull NormalizerMapping normalizer,
		@NotNull @Valid PlatformCalls calls, @NotNull @Valid ReportedRateLimit rateLimit) {

	public static final String PREFIX = "harvester.platforms.instagram";

	static final String DISCOVERY_ACCOUNT_VARIABLE = "INSTAGRAM_DISCOVERY_ACCOUNT_ID";
	static final String SYSTEM_USER_TOKEN_VARIABLE = "PLATFORM_SEC_INSTA_SYSTEM_USER_TOKEN";

	/** Where the System User token comes from, as failures name it: Instagram's own variable, else Facebook's. */
	static final String SYSTEM_USER_TOKEN_VARIABLES = SYSTEM_USER_TOKEN_VARIABLE + " (else "
			+ MetaGraphApi.SYSTEM_USER_TOKEN_VARIABLE + ")";
	static final String APP_SECRET_VARIABLE = MetaGraphApi.APP_SECRET_VARIABLE;

	boolean hasSystemCredential() {
		return !systemUserTokens().isEmpty();
	}

	/**
	 * The System User tokens Business Discovery tries, in order, leaving out any not set: Instagram's own, then
	 * Facebook's, which is used when Instagram's is missing or Meta rejects it.
	 */
	List<Secret> systemUserTokens() {
		List<Secret> tokens = new ArrayList<>();
		for (Secret token : Arrays.asList(systemUserToken, facebookSystemUserToken)) {
			if (token != null && isSet(token.reveal())) {
				tokens.add(token);
			}
		}
		return tokens;
	}

	static boolean isSet(String value) {
		return value != null && !value.isBlank();
	}
}
