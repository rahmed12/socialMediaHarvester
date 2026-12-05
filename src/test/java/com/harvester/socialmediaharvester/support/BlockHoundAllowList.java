package com.harvester.socialmediaharvester.support;

import reactor.blockhound.BlockHound;
import reactor.blockhound.integration.BlockHoundIntegration;

/** Blocking calls BlockHound may ignore, each with the reason it is safe. */
public class BlockHoundAllowList implements BlockHoundIntegration {

	@Override
	public void applyTo(BlockHound.Builder builder) {
		// SecureRandom (NativePRNG) refills its small buffer from /dev/urandom here. That read
		// never waits for entropy and returns in microseconds; any SecureRandom caller on an
		// event loop (CSRF tokens, session ids, R2DBC SCRAM nonces) can trigger it.
		builder.allowBlockingCallsInside("sun.security.provider.NativePRNG$RandomIO", "implNextBytes");
		// Thymeleaf reads a template's characters from the classpath here, once per template:
		// spring.thymeleaf.cache keeps the parsed template afterwards. Only reading happens in
		// this method; expression evaluation runs outside it and stays checked.
		builder.allowBlockingCallsInside("org.thymeleaf.templateparser.reader.BlockAwareReader", "readBytes");
		// Bean Validation loads its message bundle from the classpath here the first time a request body
		// fails validation; ResourceBundle caches it, so later failures read nothing.
		builder.allowBlockingCallsInside("org.hibernate.validator.resourceloading.PlatformResourceBundleLocator",
				"loadBundle");
	}
}
