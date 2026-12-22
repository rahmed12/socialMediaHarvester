package com.harvester.buildtools.changedlines;

import java.util.Collection;

import org.pitest.bytecode.analysis.ClassTree;
import org.pitest.mutationtest.build.InterceptorType;
import org.pitest.mutationtest.build.MutationInterceptor;
import org.pitest.mutationtest.engine.MutationDetails;
import org.pitest.mutationtest.engine.Mutater;

/** Drops the mutants on lines the lines file leaves out, in PIT's pre-scan, so a class left with none needs no JVM. */
final class ChangedLinesFilter implements MutationInterceptor {

	private static final String SOURCE_ROOT = "src/main/java/";

	private final ChangedLines changedLines;

	ChangedLinesFilter(ChangedLines changedLines) {
		this.changedLines = changedLines;
	}

	@Override
	public InterceptorType type() {
		return InterceptorType.PRE_SCAN_FILTER;
	}

	@Override
	public void begin(ClassTree clazz) {
		// Each mutant carries its own source file and line, so nothing is read per class
	}

	@Override
	public Collection<MutationDetails> intercept(Collection<MutationDetails> mutations, Mutater mutater) {
		return mutations.stream().filter(this::isOnAChangedLine).toList();
	}

	@Override
	public void end() {
		// Nothing is kept per class
	}

	private boolean isOnAChangedLine(MutationDetails mutant) {
		return changedLines.contains(sourcePath(mutant), mutant.getLineNumber());
	}

	/** As scripts/mutation-test builds it from PIT's CSV: a nested or second class shares its file's package. */
	private static String sourcePath(MutationDetails mutant) {
		String folder = mutant.getClassName().getPackage().asInternalName();
		return SOURCE_ROOT + (folder.isEmpty() ? "" : folder + "/") + mutant.getFilename();
	}
}
