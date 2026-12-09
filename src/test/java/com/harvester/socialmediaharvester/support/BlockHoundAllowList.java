package com.harvester.socialmediaharvester.support;

import reactor.blockhound.BlockHound;
import reactor.blockhound.integration.BlockHoundIntegration;

/** Blocking calls BlockHound may ignore, each with the reason it is safe. */
public class BlockHoundAllowList implements BlockHoundIntegration {

	@Override
	public void applyTo(BlockHound.Builder builder) {
		// NativePRNG refills its buffer from /dev/urandom, which never waits for entropy; any SecureRandom
		// caller on an event loop (CSRF tokens, session ids, R2DBC SCRAM nonces) can trigger it.
		builder.allowBlockingCallsInside("sun.security.provider.NativePRNG$RandomIO", "implNextBytes");
		// Thymeleaf reads each template from the classpath once (spring.thymeleaf.cache keeps it parsed);
		// expression evaluation runs outside this method and stays checked.
		builder.allowBlockingCallsInside("org.thymeleaf.templateparser.reader.BlockAwareReader", "readBytes");
		// Bean Validation loads its message bundle from the classpath here the first time a request body
		// fails validation; ResourceBundle caches it, so later failures read nothing.
		builder.allowBlockingCallsInside("org.hibernate.validator.resourceloading.PlatformResourceBundleLocator",
				"loadBundle");
	}
}
