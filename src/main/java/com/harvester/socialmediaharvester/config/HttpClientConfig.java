package com.harvester.socialmediaharvester.config;

import org.springframework.boot.webclient.WebClientCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.harvester.socialmediaharvester.client.RedactingHttpLogFilter;

/** Every {@code WebClient} built from Spring's builder logs its calls with credentials masked. */
@Configuration(proxyBeanMethods = false)
public class HttpClientConfig {

	@Bean
	WebClientCustomizer redactedHttpLogging() {
		return builder -> builder.filter(new RedactingHttpLogFilter());
	}
}
