package com.harvester.buildtools.grouping;

import java.util.Properties;

import org.pitest.classpath.CodeSource;
import org.pitest.mutationtest.build.MutationGrouper;
import org.pitest.mutationtest.build.MutationGrouperFactory;

/**
 * PIT's grouper plugin, used by the patched pitest-entry: one mutation unit, so one test JVM at a time, per thread.
 * PIT finds it through META-INF/services.
 */
public final class ClassGrouperFactory implements MutationGrouperFactory {

	@Override
	public MutationGrouper makeFactory(Properties props, CodeSource codeSource, int numberOfThreads, int unitSize) {
		return new ClassGrouper(numberOfThreads);
	}

	@Override
	public String description() {
		return "Several mutated classes per test JVM, one unit per thread";
	}
}
