package com.harvester.socialmediaharvester.support;

import java.util.Map;

import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.core.env.MapPropertySource;

/**
 * Starts each app test context's {@link PlatformApiStub} before the context binds its settings, so the test
 * profile can point every Platform's base URL at it through {@value #BASE_URL}.
 */
class PlatformApiStubInitializer implements ApplicationContextInitializer<ConfigurableApplicationContext> {

	static final String BASE_URL = "harvester.platform-api-stub.base-url";

	@Override
	public void initialize(ConfigurableApplicationContext context) {
		PlatformApiStub stub = new PlatformApiStub();
		context.getBeanFactory().registerSingleton("platformApiStub", stub);
		context.addApplicationListener(event -> {
			if (event instanceof ContextClosedEvent) {
				stub.close();
			}
		});
		context.getEnvironment().getPropertySources().addLast(
				new MapPropertySource("platformApiStub", Map.of(BASE_URL, stub.baseUrl())));
	}
}
