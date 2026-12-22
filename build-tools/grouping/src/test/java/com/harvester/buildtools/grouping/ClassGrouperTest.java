package com.harvester.buildtools.grouping;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import org.junit.jupiter.api.Test;
import org.pitest.classinfo.ClassName;
import org.pitest.mutationtest.build.MutationGrouper;
import org.pitest.mutationtest.build.MutationGrouperFactory;
import org.pitest.mutationtest.config.PluginServices;
import org.pitest.mutationtest.engine.Location;
import org.pitest.mutationtest.engine.MutationDetails;
import org.pitest.mutationtest.engine.MutationIdentifier;

/** The grouper plugin as PIT finds it through its plugin loader, packing mutants into units, one test JVM each. */
class ClassGrouperTest {

	@Test
	void packsTheClassesIntoOneUnitPerThread() {
		List<MutationDetails> mutants = mutantsOf(mutated("A", 3), mutated("B", 2), mutated("C", 1), mutated("D", 4),
				mutated("E", 2), mutated("F", 1));

		List<List<MutationDetails>> units = grouper(4).groupMutations(classesOf(mutants), mutants);

		assertThat(units).hasSize(4);
	}

	@Test
	void putsEveryClassInExactlyOneUnitWithItsMutantsTogetherAndInOrder() {
		List<MutationDetails> mutants = interleaved(mutantsOf(mutated("A", 3), mutated("B", 2), mutated("C", 1),
				mutated("D", 4), mutated("E", 2), mutated("F", 1), mutated("A$Inner", 2)));

		List<List<MutationDetails>> units = grouper(4).groupMutations(classesOf(mutants), mutants);

		assertThat(units.stream().flatMap(List::stream)).containsExactlyInAnyOrderElementsOf(mutants);
		for (ClassName name : classesOf(mutants)) {
			List<MutationDetails> ofClass = mutants.stream().filter(m -> m.getClassName().equals(name)).toList();
			assertThat(units).as(name.asJavaName()).filteredOn(unit -> unit.contains(ofClass.get(0))).singleElement()
					.satisfies(unit -> assertThat(unit).containsSequence(ofClass));
		}
	}

	@Test
	void makesOneUnitPerClassWhenThereAreFewerClassesThanThreads() {
		List<MutationDetails> mutants = mutantsOf(mutated("A", 3), mutated("B", 5));

		List<List<MutationDetails>> units = grouper(4).groupMutations(classesOf(mutants), mutants);

		assertThat(units).containsExactlyInAnyOrder(mutants.subList(0, 3), mutants.subList(3, 8));
	}

	@Test
	void makesNoUnitWithoutMutants() {
		assertThat(grouper(4).groupMutations(List.of(), List.of())).isEmpty();
	}

	/** The grouper factory PIT loads, for the given pit.threads. */
	private static MutationGrouper grouper(int threads) {
		List<MutationGrouperFactory> found = PluginServices.makeForContextLoader().findToolClasspathPlugins().stream()
				.filter(MutationGrouperFactory.class::isInstance).map(MutationGrouperFactory.class::cast).toList();
		assertThat(found).hasSize(1);
		return found.get(0).makeFactory(new Properties(), null, threads, 0);
	}

	/** The mutants of the given classes, each class's one after the other. */
	private static List<MutationDetails> mutantsOf(MutatedClass... classes) {
		List<MutationDetails> mutants = new ArrayList<>();
		for (MutatedClass mutated : classes) {
			for (int index = 0; index < mutated.mutants(); index++) {
				mutants.add(mutant(mutated.name(), index));
			}
		}
		return mutants;
	}

	private static MutatedClass mutated(String name, int mutants) {
		return new MutatedClass(name, mutants);
	}

	/** The mutants with those of different classes alternating: odd positions first, then even ones. */
	private static List<MutationDetails> interleaved(List<MutationDetails> mutants) {
		List<MutationDetails> mixed = new ArrayList<>();
		for (int start : new int[] { 1, 0 }) {
			for (int index = start; index < mutants.size(); index += 2) {
				mixed.add(mutants.get(index));
			}
		}
		return mixed;
	}

	private static MutationDetails mutant(String className, int index) {
		ClassName name = ClassName.fromString("com.example." + className);
		MutationIdentifier id = new MutationIdentifier(Location.location(name, "method", "()V"), index, "MATH");
		return new MutationDetails(id, className + ".java", "mutant " + index, 10 + index, 0);
	}

	private static List<ClassName> classesOf(List<MutationDetails> mutants) {
		return mutants.stream().map(MutationDetails::getClassName).distinct().toList();
	}

	/** A class name and how many mutants to make in it. */
	private record MutatedClass(String name, int mutants) {
	}
}
