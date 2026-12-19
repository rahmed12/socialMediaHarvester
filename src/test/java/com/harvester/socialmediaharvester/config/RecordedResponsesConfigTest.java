package com.harvester.socialmediaharvester.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.http.codec.autoconfigure.CodecsAutoConfiguration;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.webclient.autoconfigure.WebClientAutoConfiguration;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.ApplicationContext;
import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.web.reactive.function.client.WebClient;

import com.harvester.socialmediaharvester.client.MetaOAuth;
import com.harvester.socialmediaharvester.client.Platform;
import com.harvester.socialmediaharvester.client.PlatformLogin;
import com.harvester.socialmediaharvester.controller.RecordedConsentController;
import com.harvester.socialmediaharvester.model.GrantableAccount;
import com.harvester.socialmediaharvester.model.RecordedConsent;
import com.harvester.socialmediaharvester.model.Secret;
import com.harvester.socialmediaharvester.platform.facebook.FacebookConfig;
import com.harvester.socialmediaharvester.platform.facebook.FacebookPlatform;
import com.harvester.socialmediaharvester.platform.instagram.InstagramConfig;
import com.harvester.socialmediaharvester.platform.instagram.InstagramPlatform;
import com.harvester.socialmediaharvester.platform.youtube.YouTubeConfig;
import com.harvester.socialmediaharvester.platform.youtube.YouTubeLogin;
import com.harvester.socialmediaharvester.platform.youtube.YouTubeSettings;
import com.harvester.socialmediaharvester.platform.youtube.YouTubeWebClients;
import com.harvester.socialmediaharvester.security.TokenEncryptor;
import com.harvester.socialmediaharvester.support.FakeRateLimitCounter;
import com.harvester.socialmediaharvester.support.PlatformApiStub;

import mockwebserver3.RecordedRequest;
import reactor.test.StepVerifier;
import tools.jackson.databind.JsonNode;

class RecordedResponsesConfigTest {

	private static final URI RETURN_ADDRESS = URI.create("http://localhost:8080/connect/callback/youtube");

	private final PlatformApiStub platformApi = new PlatformApiStub();

	private final ApplicationContextRunner app = new ApplicationContextRunner()
			.withInitializer(new ConfigDataApplicationContextInitializer())
			.withConfiguration(AutoConfigurations.of(JacksonAutoConfiguration.class, CodecsAutoConfiguration.class,
					WebClientAutoConfiguration.class))
			.withBean(Clock.class, Clock::systemUTC)
			.withUserConfiguration(HttpClientConfig.class, RecordedResponsesConfig.class, YouTubeConfig.class);

	@AfterEach
	void stopTheStub() {
		platformApi.close();
	}

	@Test
	void underLocalYouTubesClientIsAnsweredFromTheRecordings() {
		app.withPropertyValues("spring.profiles.active=local").run(started -> {
			StepVerifier.create(nbaChannel(started.getBean(YouTubeWebClients.class).dataApi())
							.retrieve().bodyToMono(JsonNode.class))
					.assertNext(answer -> assertThat(answer.at("/items/0/id").asString())
							.isEqualTo("UCWJ2lWNubArHWmf3FIHbfcQ"))
					.verifyComplete();
			assertThat(platformApi.requestsReceived()).isZero();
		});
	}

	@Test
	void underLocalTheRecordingsAreDecodedWithBootsCodecSettings() {
		app.withPropertyValues("spring.profiles.active=local", "spring.http.codecs.max-in-memory-size=16B")
				.run(started -> StepVerifier.create(nbaChannel(started.getBean(YouTubeWebClients.class).dataApi())
								.retrieve().bodyToMono(JsonNode.class))
						.expectErrorSatisfies(failure -> assertThat(failure)
								.hasRootCauseInstanceOf(DataBufferLimitException.class))
						.verify(Duration.ofSeconds(5)));
	}

	@Test
	void underDevYouTubesClientSendsItsCallOut() {
		platformApi.enqueueRecorded("youtube/channels-for-handle-known.json");

		app.withPropertyValues("spring.profiles.active=dev", YouTubeSettings.PREFIX + ".base-url="
				+ platformApi.baseUrl()).run(started -> {
					assertThat(started).doesNotHaveBean(RecordedResponsesConfig.RECORDED_PLATFORM_RESPONSES);
					StepVerifier.create(nbaChannel(started.getBean(YouTubeWebClients.class).dataApi())
									.retrieve().bodyToMono(JsonNode.class))
							.assertNext(answer -> assertThat(answer.at("/items/0/id").asString())
									.isEqualTo("UCWJ2lWNubArHWmf3FIHbfcQ"))
							.verifyComplete();
					RecordedRequest sent = platformApi.takeRequest();
					assertThat(sent.getUrl().encodedPath()).isEqualTo("/channels");
				});
	}

	@Test
	void underLocalEveryPlatformLoginStartsOnTheRecordedConsentPage() {
		local().run(started -> {
			String recordedConsentPage = started.getEnvironment().getProperty(ConnectProperties.PREFIX + ".public-url")
					+ RecordedConsentController.PATH;
			for (String platformKey : List.of("youtube", "instagram", "facebook")) {
				assertThat(platformLogin(started, platformKey).consentPage(RETURN_ADDRESS, "a-state").toString())
						.startsWith(recordedConsentPage + "?");
			}
		});
	}

	@Test
	void underLocalAYouTubeGrantIsFinishedAndRefreshedFromTheRecordings() {
		local().run(started -> {
			PlatformLogin youTube = platformLogin(started, "youtube");
			StepVerifier.create(youTube.finish(RecordedConsent.CODE, RETURN_ADDRESS, FakeRateLimitCounter.unlimited()))
					.assertNext(grant -> assertThat(grant.accounts()).extracting(GrantableAccount::name)
							.containsExactly("@nba", "@nbahistory"))
					.verifyComplete();
			StepVerifier.create(youTube.refresh(new Secret("1//fixture-owner-refresh-token")))
					.assertNext(tokens -> assertThat(
							tokens.accessToken().reveal().equals("ya29.fixture-owner-refreshed-access-token")).isTrue())
					.verifyComplete();
			assertThat(platformApi.requestsReceived()).isZero();
		});
	}

	@Test
	void underLocalAnInstagramGrantIsFinishedFromTheRecordings() {
		local().run(started -> StepVerifier.create(platformLogin(started, "instagram")
						.finish(RecordedConsent.CODE, RETURN_ADDRESS, FakeRateLimitCounter.unlimited()))
				.assertNext(grant -> {
					assertThat(grant.grantedBy().name()).isEqualTo("Jane Owner");
					assertThat(grant.accounts()).extracting(GrantableAccount::name)
							.containsExactly("@nba", "@nbahistory");
				})
				.verifyComplete());
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "c2V0LWtleS1vZi10aGUtcGVyc29uLTMyLWJ5dGVzISE=" })
	void underLocalOwnerTokensAreStoredWithItsOwnKeyWhateverTheKeyVariableHolds(String keyVariable) {
		app.withPropertyValues("spring.profiles.active=local",
				TokenEncryptionProperties.KEY_VARIABLE + "=" + keyVariable).run(started -> {
					TokenEncryptionProperties settings = Binder.get(started.getEnvironment())
							.bind(TokenEncryptionProperties.PREFIX, TokenEncryptionProperties.class).get();
					TokenEncryptor encryptor = new TokenEncryptor(settings);
					assertThat(settings.key().reveal().equals(keyVariable)).isFalse();
					assertThat(encryptor.decrypt(encryptor.encrypt(new Secret("an-owner-token"))).reveal()
							.equals("an-owner-token")).isTrue();
				});
	}

	private ApplicationContextRunner local() {
		return app.withPropertyValues("spring.profiles.active=local", MetaOAuth.APP_ID_VARIABLE + "=")
				.withUserConfiguration(YouTubeLogin.class, InstagramConfig.class, InstagramPlatform.class,
						FacebookConfig.class, FacebookPlatform.class);
	}

	private static PlatformLogin platformLogin(ApplicationContext started, String platformKey) {
		if ("youtube".equals(platformKey)) {
			return started.getBean(YouTubeLogin.class);
		}
		return started.getBeansOfType(Platform.class).values().stream()
				.filter(platform -> platform.key().equals(platformKey))
				.findFirst().orElseThrow()
				.platformLogin().orElseThrow();
	}

	private static WebClient.RequestHeadersSpec<?> nbaChannel(WebClient dataApi) {
		return dataApi.get().uri(uri -> uri.path("/channels").queryParam("part", "id")
				.queryParam("forHandle", "{handle}").build("@NBA"));
	}
}
