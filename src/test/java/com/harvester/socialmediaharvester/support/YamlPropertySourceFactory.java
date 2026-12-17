package com.harvester.socialmediaharvester.support;

import java.io.IOException;
import java.util.List;

import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.core.io.support.PropertySourceFactory;

/** Lets {@code @TestPropertySource} read a YAML file: Spring's default factory reads only properties and XML. */
class YamlPropertySourceFactory implements PropertySourceFactory {

	/** The test profile's settings, which every app test reads through this factory. */
	static final String TEST_CONFIG = "application-test.yml";

	@Override
	public PropertySource<?> createPropertySource(String name, EncodedResource resource) throws IOException {
		String sourceName = name != null ? name : resource.getResource().getFilename();
		List<PropertySource<?>> documents = new YamlPropertySourceLoader().load(sourceName, resource.getResource());
		if (documents.size() != 1) {
			throw new IllegalStateException(sourceName + " must hold one YAML document, not " + documents.size());
		}
		return documents.get(0);
	}
}
