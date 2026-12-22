package com.harvester.buildtools.grouping;

import org.pitest.boot.HotSwapAgent;
import org.pitest.classinfo.ClassName;
import org.pitest.classpath.ClassloaderByteArraySource;
import org.pitest.mutationtest.engine.Mutant;
import org.pitest.mutationtest.environment.ResetEnvironment;
import org.pitest.mutationtest.execute.CatchNewClassLoadersTransformer;

/**
 * When the next mutant is in another class than the last one, puts the last class's original bytecode back, so its
 * last mutant can't change the next class's verdicts. PIT itself never mutates more than one class per JVM.
 */
final class RestoreLastClass implements ResetEnvironment {

	private final ClassLoader loader;
	// Where PIT's test JVM reads the bytecode it makes the mutants from
	private final ClassloaderByteArraySource originals;
	private ClassName last;

	RestoreLastClass(ClassLoader loader) {
		this.loader = loader;
		this.originals = new ClassloaderByteArraySource(loader);
	}

	@Override
	public void resetFor(Mutant next) {
		ClassName name = next.getDetails().getClassName();
		if (last != null && !last.equals(name)) {
			restore(last);
		}
		last = name;
	}

	private void restore(ClassName name) {
		byte[] original = originals.getBytes(name.asJavaName())
				.orElseThrow(() -> new IllegalStateException("No bytecode on the classpath for " + name.asJavaName()));
		// PIT's transformer hands the class's current mutant to every load and redefinition of the class, the hot swap
		// below included: it must hold the original first, or the swap puts the mutant back
		CatchNewClassLoadersTransformer.setMutant(name.asInternalName(), original);
		try {
			if (!HotSwapAgent.hotSwap(Class.forName(name.asJavaName(), false, loader), original)) {
				throw new IllegalStateException("Could not put back the original bytecode of " + name.asJavaName());
			}
		} catch (ClassNotFoundException e) {
			throw new IllegalStateException("Mutated class not found: " + name.asJavaName(), e);
		}
	}
}
