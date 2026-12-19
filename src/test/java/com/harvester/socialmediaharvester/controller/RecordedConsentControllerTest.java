package com.harvester.socialmediaharvester.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.util.UriComponentsBuilder;

import com.harvester.socialmediaharvester.exception.GlobalExceptionHandler;
import com.harvester.socialmediaharvester.model.RecordedConsent;
import com.harvester.socialmediaharvester.service.ConnectService;
import com.harvester.socialmediaharvester.support.AppTest;

/** Bound by hand: the page is the local profile's, and tests run in the test profile. */
@AppTest
class RecordedConsentControllerTest {

	private static final String OWN_CALLBACK = "http://harvester.test/connect/callback/";

	@Autowired
	ConnectService connect;

	@Autowired
	GlobalExceptionHandler exceptionHandler;

	private WebTestClient owner;

	@BeforeEach
	void bindTheRecordedConsentPage() {
		owner = WebTestClient.bindToController(new RecordedConsentController(connect))
				.controllerAdvice(exceptionHandler)
				.build();
	}

	@ParameterizedTest
	@ValueSource(strings = { "youtube", "instagram", "facebook" })
	void approvesAtOnceBackToThePlatformsCallbackWithTheRecordedCodeAndTheSameState(String platformKey) {
		URI approved = owner.get().uri(consentPage(OWN_CALLBACK + platformKey, "a state & more"))
				.exchange()
				.expectStatus().isFound()
				.expectBody().returnResult().getResponseHeaders().getLocation();

		assertThat(approved).hasScheme("http").hasHost("harvester.test").hasPath("/connect/callback/" + platformKey);
		assertThat(UriComponentsBuilder.fromUri(approved).build(true).getQueryParams().toSingleValueMap())
				.isEqualTo(Map.of("code", RecordedConsent.CODE, "state", "a%20state%20%26%20more"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "https://evil.example/connect/callback/youtube",
			"http://harvester.test.evil.example/connect/callback/youtube", "/connect/callback/youtube",
			OWN_CALLBACK + "myspace", OWN_CALLBACK + "youtube/more", OWN_CALLBACK + "youtube?next=x" })
	void refusesToSendTheOwnerAnywhereButTheAppsOwnCallback(String redirectUri) {
		owner.get().uri(consentPage(redirectUri, "a-state"))
				.exchange()
				.expectStatus().isBadRequest()
				.expectHeader().doesNotExist("Location")
				.expectBody().jsonPath("$.detail")
				.isEqualTo("The recorded consent page sends owners back only to this app's Platform callbacks");
	}

	private static URI consentPage(String redirectUri, String state) {
		return UriComponentsBuilder.fromPath(RecordedConsentController.PATH)
				.queryParam("client_id", "an-app")
				.queryParam("redirect_uri", "{redirectUri}")
				.queryParam("state", "{state}")
				.encode()
				.buildAndExpand(redirectUri, state)
				.toUri();
	}
}
