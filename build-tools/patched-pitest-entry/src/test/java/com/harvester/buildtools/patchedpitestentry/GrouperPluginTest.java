package com.harvester.buildtools.patchedpitestentry;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Collection;
import java.util.List;
import java.util.Properties;

import org.junit.jupiter.api.Test;
import org.pitest.classpath.CodeSource;
import org.pitest.mutationtest.build.DefaultMutationGrouperFactory;
import org.pitest.mutationtest.build.MutationGrouper;
import org.pitest.mutationtest.build.MutationGrouperFactory;
import org.pitest.mutationtest.config.PluginServices;
import org.pitest.mutationtest.config.ReportOptions;
import org.pitest.mutationtest.config.Services;
import org.pitest.mutationtest.config.SettingsFactory;

/**
 * PIT's SettingsFactory, compiled at install time from the configured PIT version's source with grouper-plugin.diff
 * applied: it takes the grouper plugin when exactly one is found, and PIT's default otherwise.
 */
class GrouperPluginTest {

	@Test
	void theOneGrouperPluginFoundGroupsTheMutants() {
		MutationGrouperFactory plugin = new Grouper("ours");

		assertThat(grouperWith(List.of(plugin))).isSameAs(plugin);
	}

	@Test
	void withNoGrouperPluginPitGroupsAsBefore() {
		assertThat(grouperWith(List.of())).isInstanceOf(DefaultMutationGrouperFactory.class);
	}

	@Test
	void withTwoGrouperPluginsPitGroupsAsBefore() {
		assertThat(grouperWith(List.of(new Grouper("one"), new Grouper("other"))))
				.isInstanceOf(DefaultMutationGrouperFactory.class);
	}

	private static MutationGrouperFactory grouperWith(List<MutationGrouperFactory> groupers) {
		return new SettingsFactory(new ReportOptions(), new PluginServices(new Found(groupers))).getMutationGrouper();
	}

	/** PIT's plugin loader, finding the given groupers and no other plugin. */
	private record Found(List<MutationGrouperFactory> groupers) implements Services {

		@Override
		public <S> Collection<S> load(Class<S> type) {
			return groupers.stream().filter(type::isInstance).map(type::cast).toList();
		}
	}

	private record Grouper(String description) implements MutationGrouperFactory {

		@Override
		public MutationGrouper makeFactory(Properties props, CodeSource codeSource, int numberOfThreads,
				int unitSize) {
			throw new UnsupportedOperationException("not called by SettingsFactory");
		}
	}
}
