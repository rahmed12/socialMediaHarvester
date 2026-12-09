package com.harvester.socialmediaharvester.support;

import java.util.Map;

import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.core.env.MapPropertySource;

/**
 * Starts each app test context's {@link PlatformApiStub} before settings bind, for {@value #BASE_URL}.
 * It always answers Instagram's once-per-start discovery-account lookup, so tests queue only their own calls.
 */
class PlatformApiStubInitializer implements ApplicationContextInitializer<ConfigurableApplicationContext> {

	static final String BASE_URL = "harvester.platform-api-stub.base-url";

	/** Instagram's discovery-account lookup, as {@code platforms/instagram.yml}'s API version asks for it. */
	private static final String INSTAGRAM_DISCOVERY_LOOKUP = "/facebook-graph/v27.0/me/accounts";
	private static final String INSTAGRAM_DISCOVERY_LOOKUP_FIELDS = "name,instagram_business_account";

	@Override
	public void initialize(ConfigurableApplicationContext context) {
		PlatformApiStub stub = new PlatformApiStub();
		stub.answerAlways(INSTAGRAM_DISCOVERY_LOOKUP, INSTAGRAM_DISCOVERY_LOOKUP_FIELDS,
				"instagram/me-accounts-discovery-ours.json");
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
