package com.harvester.buildtools.changedlines;

import java.nio.file.Path;

import org.pitest.mutationtest.build.InterceptorParameters;
import org.pitest.mutationtest.build.MutationInterceptor;
import org.pitest.mutationtest.build.MutationInterceptorFactory;
import org.pitest.plugin.Feature;
import org.pitest.plugin.FeatureParameter;

/** PIT feature {@code +CHANGED_LINES(file[<lines file>])}, off unless named; PIT finds it through META-INF/services. */
public final class ChangedLinesFilterFactory implements MutationInterceptorFactory {

	private static final String NAME = "CHANGED_LINES";
	private static final FeatureParameter FILE = FeatureParameter.named("file")
			.withDescription("The lines file scripts/mutation-test writes: 'path line' or 'path *' per line");

	@Override
	public MutationInterceptor createInterceptor(InterceptorParameters params) {
		String file = params.getString(FILE).orElseThrow(
				() -> new IllegalArgumentException(NAME + " needs its lines file: +" + NAME + "(file[<path>])"));
		return new ChangedLinesFilter(ChangedLines.read(Path.of(file)));
	}

	@Override
	public Feature provides() {
		return Feature.named(NAME).withOnByDefault(false).withDescription(description()).withParameter(FILE);
	}

	@Override
	public String description() {
		return "Makes mutants only on the listed lines and in the files listed whole";
	}
}
