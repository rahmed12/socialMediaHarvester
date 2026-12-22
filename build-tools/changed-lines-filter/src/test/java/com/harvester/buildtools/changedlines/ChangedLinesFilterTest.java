package com.harvester.buildtools.changedlines;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.pitest.classinfo.ClassName;
import org.pitest.classpath.ClassloaderByteArraySource;
import org.pitest.mutationtest.EngineArguments;
import org.pitest.mutationtest.MutationConfig;
import org.pitest.mutationtest.build.CompoundInterceptorFactory;
import org.pitest.mutationtest.build.InterceptorType;
import org.pitest.mutationtest.build.MutationInterceptor;
import org.pitest.mutationtest.build.MutationInterceptorFactory;
import org.pitest.mutationtest.build.MutationSource;
import org.pitest.mutationtest.config.PluginServices;
import org.pitest.mutationtest.config.ReportOptions;
import org.pitest.mutationtest.engine.MutationDetails;
import org.pitest.mutationtest.engine.gregor.config.GregorEngineFactory;
import org.pitest.plugin.FeatureParser;

/**
 * The CHANGED_LINES feature as PIT runs it: found through PIT's plugin loader, switched on by a feature string, and
 * applied to the mutants PIT's own engine finds in the sample classes.
 */
class ChangedLinesFilterTest {

	private static final String SAMPLE = "com.harvester.buildtools.changedlines.sample.";
	private static final String SAMPLE_FOLDER = "com/harvester/buildtools/changedlines/sample/";
	private static final String MUTABLE_FILE = ChangedLinesFilter.SOURCE_ROOT + SAMPLE_FOLDER + "Mutable.java";
	private static final String UNLISTED_FILE = ChangedLinesFilter.SOURCE_ROOT + SAMPLE_FOLDER + "Unlisted.java";
	private static final Path MUTABLE_SOURCE = Path.of("src/test/java/" + SAMPLE_FOLDER + "Mutable.java");
	private static final List<String> MUTABLE_CLASSES = List.of(SAMPLE + "Mutable", SAMPLE + "Mutable$Nested",
			SAMPLE + "Mutable$1", SAMPLE + "SecondTopLevel");
	private static final List<String> UNLISTED_CLASSES = List.of(SAMPLE + "Unlisted");

	@TempDir
	Path temp;

	@Test
	void keepsOnlyTheMutantsOnAListedLine() throws IOException {
		int line = lineOf("// outer");
		Path lines = linesFile(MUTABLE_FILE + " " + line);

		List<MutationDetails> kept = mutants(feature(lines), MUTABLE_CLASSES);

		assertThat(kept).isNotEmpty().allSatisfy(mutant -> assertThat(mutant.getLineNumber()).isEqualTo(line));
		assertThat(kept).containsExactlyInAnyOrderElementsOf(onLine(mutants(List.of(), MUTABLE_CLASSES), line));
	}

	@ParameterizedTest
	@CsvSource({
		"// nested, Mutable$Nested, nested",
		"// anonymous, Mutable$1, getAsInt",
		"// lambda, Mutable, lambda$doubled$0",
		"// second top-level, SecondTopLevel, second" })
	void keepsAListedLineOfAClassInsideTheFile(String marker, String mutatedClass, String method) throws IOException {
		int line = lineOf(marker);
		Path lines = linesFile(MUTABLE_FILE + " " + line);

		List<MutationDetails> kept = mutants(feature(lines), MUTABLE_CLASSES);

		assertThat(kept).anySatisfy(mutant -> {
			assertThat(mutant.getClassName().asJavaName()).isEqualTo(SAMPLE + mutatedClass);
			assertThat(mutant.getMethod()).isEqualTo(method);
		});
		assertThat(kept).containsExactlyInAnyOrderElementsOf(onLine(mutants(List.of(), MUTABLE_CLASSES), line));
	}

	@Test
	void keepsEveryMutantOfAFileListedWholeAndNoneOfAnUnlistedFile() throws IOException {
		Path lines = linesFile(MUTABLE_FILE + " *");
		List<String> classes = Stream.concat(MUTABLE_CLASSES.stream(), UNLISTED_CLASSES.stream()).toList();

		List<MutationDetails> kept = mutants(feature(lines), classes);

		assertThat(kept).containsExactlyInAnyOrderElementsOf(mutants(List.of(), MUTABLE_CLASSES));
		assertThat(mutants(List.of(), UNLISTED_CLASSES)).isNotEmpty().doesNotContainAnyElementsOf(kept);
	}

	@Test
	void keepsEveryListedLineAcrossFilesAndWholeFiles() throws IOException {
		int outer = lineOf("// outer");
		int nested = lineOf("// nested");
		Path lines = linesFile(MUTABLE_FILE + " " + outer, "", UNLISTED_FILE + " *", MUTABLE_FILE + " " + nested);
		List<String> classes = Stream.concat(MUTABLE_CLASSES.stream(), UNLISTED_CLASSES.stream()).toList();

		List<MutationDetails> kept = mutants(feature(lines), classes);

		List<MutationDetails> all = mutants(List.of(), MUTABLE_CLASSES);
		assertThat(kept).containsExactlyInAnyOrderElementsOf(Stream.of(onLine(all, outer), onLine(all, nested),
				mutants(List.of(), UNLISTED_CLASSES)).flatMap(List::stream).toList());
	}

	@Test
	void dropsTheMutantsOnUnlistedLinesInPitsPreScanToo() throws IOException {
		int line = lineOf("// outer");
		Path lines = linesFile(MUTABLE_FILE + " " + line);

		List<MutationDetails> kept = mutants(feature(lines), MUTABLE_CLASSES, InterceptorType::includeInPrescan);

		assertThat(kept).isNotEmpty().allSatisfy(mutant -> assertThat(mutant.getLineNumber()).isEqualTo(line));
	}

	@Test
	void isOffUnlessItsFeatureIsNamed() throws IOException {
		List<MutationDetails> all = mutants(List.of(), MUTABLE_CLASSES);

		assertThat(all).anySatisfy(mutant -> assertThat(mutant.getLineNumber()).isEqualTo(lineOf("// other outer")));
	}

	@Test
	void namesTheLinesFileItCannotRead() {
		Path missing = temp.resolve("missing.lines");

		assertThatThrownBy(() -> mutants(feature(missing), MUTABLE_CLASSES)).hasMessageContaining(missing.toString());
	}

	@Test
	void namesTheEntryItCannotRead() throws IOException {
		Path lines = linesFile(MUTABLE_FILE + " ten");

		assertThatThrownBy(() -> mutants(feature(lines), MUTABLE_CLASSES)).hasMessageContaining(MUTABLE_FILE + " ten");
	}

	@Test
	void asksForItsLinesFileWhenNoneIsGiven() {
		assertThatThrownBy(() -> mutants(List.of("+CHANGED_LINES"), MUTABLE_CLASSES))
				.hasMessageContaining("+CHANGED_LINES(file[<path>])");
	}

	private static int lineOf(String marker) throws IOException {
		List<String> source = Files.readAllLines(MUTABLE_SOURCE);
		for (int index = 0; index < source.size(); index++) {
			if (source.get(index).endsWith(marker)) {
				return index + 1;
			}
		}
		throw new IllegalArgumentException("No line in " + MUTABLE_SOURCE + " ends with " + marker);
	}

	private Path linesFile(String... entries) throws IOException {
		return Files.write(temp.resolve("mutation-test.lines"), List.of(entries));
	}

	private static List<String> feature(Path lines) {
		return List.of("+CHANGED_LINES(file[" + lines + "])");
	}

	private static List<MutationDetails> onLine(Collection<MutationDetails> mutants, int line) {
		return mutants.stream().filter(mutant -> mutant.getLineNumber() == line).toList();
	}

	private static List<MutationDetails> mutants(List<String> features, List<String> classes) {
		return mutants(features, classes, type -> true);
	}

	/**
	 * The mutants PIT makes in {@code classes} with {@code features} on, through this project's interceptors of the
	 * {@code stage}'s types: PIT's pre-scan, before coverage, runs only those that {@code includeInPrescan}.
	 */
	private static List<MutationDetails> mutants(List<String> features, List<String> classes,
			Predicate<InterceptorType> stage) {
		ClassloaderByteArraySource bytes = ClassloaderByteArraySource.fromContext();
		Collection<MutationInterceptorFactory> ours = PluginServices.makeForContextLoader().findInterceptors().stream()
				.filter(ChangedLinesFilterTest::isOurs)
				.toList();
		MutationInterceptor interceptor = new CompoundInterceptorFactory(
				new FeatureParser().parseFeatures(features), ours)
				.createInterceptor(new ReportOptions(), null, bytes, null, null, null)
				.filter(stage);
		MutationConfig engine = new MutationConfig(new GregorEngineFactory().createEngine(EngineArguments.arguments()),
				null);
		MutationSource source = new MutationSource(engine, mutant -> List.of(), bytes, interceptor);
		return classes.stream().map(ClassName::fromString).map(source::createMutations).flatMap(Collection::stream)
				.toList();
	}

	private static boolean isOurs(MutationInterceptorFactory factory) {
		return factory.getClass().getPackageName().equals(ChangedLinesFilterTest.class.getPackageName());
	}
}
