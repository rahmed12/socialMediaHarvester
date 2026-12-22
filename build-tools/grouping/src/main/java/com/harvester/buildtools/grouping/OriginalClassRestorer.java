package com.harvester.buildtools.grouping;

import org.pitest.mutationtest.environment.EnvironmentResetPlugin;
import org.pitest.mutationtest.environment.ResetEnvironment;
import org.pitest.util.IsolationUtils;

/**
 * PIT's reset plugin, run in each test JVM before every mutant. PIT finds it through META-INF/services, and puts this
 * jar on the test JVMs' classpath since the manifest names it.
 */
public final class OriginalClassRestorer implements EnvironmentResetPlugin {

	@Override
	public ResetEnvironment make() {
		return new RestoreLastClass(IsolationUtils.getContextClassLoader());
	}

	@Override
	public String description() {
		return "Puts a mutated class's original bytecode back before another class's mutants run";
	}
}
