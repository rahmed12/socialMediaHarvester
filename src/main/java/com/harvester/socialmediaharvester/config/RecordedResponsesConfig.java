package com.harvester.socialmediaharvester.config;

import java.time.Clock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.http.codec.CodecCustomizer;
import org.springframework.boot.webclient.WebClientCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.web.reactive.function.client.ExchangeFunctions;
import org.springframework.web.reactive.function.client.ExchangeStrategies;

import com.harvester.socialmediaharvester.client.recorded.RecordedResponsesConnector;

/**
 * Under {@code local}, every {@code WebClient} built from Spring's builder answers from recorded responses and sends
 * nothing, so a Platform key, real or not, never leaves the process. {@code dev} and {@code prod} call the Platforms.
 */
@Configuration(proxyBeanMethods = false)
@Profile("local")
public class RecordedResponsesConfig {

	static final String RECORDED_PLATFORM_RESPONSES = "recordedPlatformResponses";

	private static final Logger log = LoggerFactory.getLogger(RecordedResponsesConfig.class);

	/**
	 * Plugs the connector in as the builder's exchange function, the one setting that outranks the connector
	 * {@code PlatformCalls.webClientBuilder} sets; decoding uses the codecs Boot gives the builder.
	 */
	@Bean(RECORDED_PLATFORM_RESPONSES)
	WebClientCustomizer recordedPlatformResponses(ObjectProvider<CodecCustomizer> codecCustomizers, Clock clock) {
		ExchangeStrategies codecs = ExchangeStrategies.builder()
				.codecs(configurer -> codecCustomizers.orderedStream()
						.forEach(customizer -> customizer.customize(configurer)))
				.build();
		RecordedResponsesConnector connector = new RecordedResponsesConnector(clock);
		log.info("Profile local: Platform calls are answered from recorded responses and none are sent out; "
				+ "SPRING_PROFILES_ACTIVE=dev calls the real Platforms");
		return builder -> builder.exchangeFunction(ExchangeFunctions.create(connector, codecs));
	}
}
