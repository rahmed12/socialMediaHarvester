package com.harvester.buildtools.grouping;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.pitest.classinfo.ClassName;
import org.pitest.mutationtest.build.MutationGrouper;
import org.pitest.mutationtest.engine.MutationDetails;

/**
 * Packs the mutated classes into as many units as there are threads, fewer when there are fewer classes. A class's
 * mutants stay together in one unit, one after the other, and each class goes to the unit with the fewest mutants so
 * far, the classes with the most mutants first, so the threads finish at about the same time.
 */
final class ClassGrouper implements MutationGrouper {

	private final int units;

	ClassGrouper(int threads) {
		this.units = Math.max(1, threads);
	}

	@Override
	public List<List<MutationDetails>> groupMutations(Collection<ClassName> codeClasses,
			Collection<MutationDetails> mutations) {
		Map<ClassName, List<MutationDetails>> byClass = new LinkedHashMap<>();
		for (MutationDetails mutant : mutations) {
			byClass.computeIfAbsent(mutant.getClassName(), name -> new ArrayList<>()).add(mutant);
		}
		List<List<MutationDetails>> classes = new ArrayList<>(byClass.values());
		classes.sort(Comparator.<List<MutationDetails>>comparingInt(List::size).reversed()
				.thenComparing(mutants -> mutants.get(0).getClassName().asJavaName()));

		List<List<MutationDetails>> packed = new ArrayList<>();
		for (List<MutationDetails> mutants : classes) {
			if (packed.size() < units) {
				packed.add(new ArrayList<>(mutants));
			} else {
				packed.stream().min(Comparator.comparingInt(List::size)).orElseThrow().addAll(mutants);
			}
		}
		return packed;
	}
}
