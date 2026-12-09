package com.harvester.socialmediaharvester.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.convert.DurationStyle;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;

import com.harvester.socialmediaharvester.support.AppTest;
import com.harvester.socialmediaharvester.support.PlatformApiStub;

import io.netty.handler.timeout.ReadTimeoutException;
import mockwebserver3.MockResponse;
import reactor.test.StepVerifier;

/** Every {@code WebClient} built from Spring's builder times out, even one that sets no timeout of its own. */
@AppTest
@TestPropertySource(properties = "spring.http.clients.read-timeout=500ms")
class HttpClientTimeoutTest {

	@Autowired
	WebClient.Builder webClients;

	@Autowired
	PlatformApiStub platformApi;

	@Test
	void theAppSetsADefaultConnectAndReadTimeout() throws IOException {
		PropertySource<?> shared = new YamlPropertySourceLoader()
				.load("application.yml", new ClassPathResource("application.yml")).getFirst();

		for (String timeout : new String[] { "spring.http.clients.connect-timeout",
				"spring.http.clients.read-timeout" }) {
			Object value = shared.getProperty(timeout);
			assertThat(value).as("%s in application.yml", timeout).isNotNull();
			assertThat(DurationStyle.detectAndParse(value.toString())).as(timeout).isPositive();
		}
	}

	@Test
	void aWebClientFromSpringsBuilderTimesOutWithTheDefaultTimeout() {
		platformApi.enqueue(new MockResponse.Builder().code(200).body("{}").headersDelay(5, TimeUnit.SECONDS).build());
		WebClient plain = webClients.clone().baseUrl(platformApi.baseUrl()).build();

		StepVerifier.create(plain.get().uri("/slow").retrieve().bodyToMono(String.class))
				.expectErrorSatisfies(failure -> {
					assertThat(failure).isInstanceOf(WebClientRequestException.class);
					assertThat(failure.getCause()).isInstanceOf(ReadTimeoutException.class);
				})
				.verify(Duration.ofSeconds(3));
	}
}
