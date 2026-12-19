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

@Configuration(proxyBeanMethods = false)
@Profile("local")
public class RecordedResponsesConfig {

	static final String RECORDED_PLATFORM_RESPONSES = "recordedPlatformResponses";

	private static final Logger log = LoggerFactory.getLogger(RecordedResponsesConfig.class);

	/** An exchange function, not a connector: it outranks the connector PlatformCalls.webClientBuilder sets. */
	@Bean(RECORDED_PLATFORM_RESPONSES)
	WebClientCustomizer recordedPlatformResponses(ObjectProvider<CodecCustomizer> codecCustomizers, Clock clock) {
		RecordedResponsesConnector connector = new RecordedResponsesConnector(clock);
		log.info("Profile local: Platform calls are answered from recorded responses and none are sent out; "
				+ "SPRING_PROFILES_ACTIVE=dev calls the real Platforms");
		return builder -> builder.exchangeFunction(ExchangeFunctions.create(connector, bootsCodecs(codecCustomizers)));
	}

	private static ExchangeStrategies bootsCodecs(ObjectProvider<CodecCustomizer> codecCustomizers) {
		return ExchangeStrategies.builder()
				.codecs(configurer -> codecCustomizers.orderedStream()
						.forEach(customizer -> customizer.customize(configurer)))
				.build();
	}
}
