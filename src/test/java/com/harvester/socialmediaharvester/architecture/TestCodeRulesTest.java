package com.harvester.socialmediaharvester.architecture;

import static com.tngtech.archunit.base.DescribedPredicate.describe;
import static com.tngtech.archunit.lang.conditions.ArchConditions.have;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.boot.test.context.SpringBootTest;

import com.harvester.socialmediaharvester.SocialMediaHarvesterApplication;
import com.harvester.socialmediaharvester.client.PlatformHarvester;
import com.harvester.socialmediaharvester.client.PlatformHarvesterContract;
import com.harvester.socialmediaharvester.support.AppTest;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/** The mechanical rules for test code: how tests boot the app, where they live, which contracts they run. */
@AnalyzeClasses(packagesOf = SocialMediaHarvesterApplication.class,
		importOptions = ImportOption.OnlyIncludeTests.class)
class TestCodeRulesTest {

	private static final String ROOT = "com.harvester.socialmediaharvester";

	private static final JavaClasses MAIN = new ClassFileImporter()
			.withImportOption(new ImportOption.DoNotIncludeTests())
			.importPackagesOf(SocialMediaHarvesterApplication.class);

	@ArchTest
	static final ArchRule testsBootTheAppOnlyAsAnAppTest = classes()
			.that().areMetaAnnotatedWith(SpringBootTest.class).and().areNotAnnotations()
			.should().beAnnotatedWith(AppTest.class)
			.because("@AppTest boots the app one way: the test profile, this run's own schema and the harness reset");

	@ArchTest
	static final ArchRule testPackagesMirrorMain = classes()
			.should().resideInAnyPackage(Stream.concat(
					MAIN.stream().map(JavaClass::getPackageName).distinct(),
					Stream.of(ROOT + ".architecture..", ROOT + ".smoke..", ROOT + ".support.."))
					.toArray(String[]::new))
			.because("a test sits in the package of the class it tests; "
					+ "only architecture, smoke and support have no main package");

	/**
	 * Every Harvester in main has a non-abstract {@link PlatformHarvesterContract} test in its own package, where a
	 * Platform's contract test lives beside its plug-in.
	 */
	@ArchTest
	static void everyHarvesterPassesTheContract(JavaClasses testClasses) {
		Set<String> packagesWithAContractTest = testClasses.stream()
				.filter(test -> test.isAssignableTo(PlatformHarvesterContract.class))
				.filter(test -> !test.getModifiers().contains(JavaModifier.ABSTRACT))
				.map(JavaClass::getPackageName)
				.collect(Collectors.toSet());

		classes().that().implement(PlatformHarvester.class).and().areNotInterfaces()
				.should(have(describe("a PlatformHarvesterContract test in its package",
						(JavaClass harvester) -> packagesWithAContractTest.contains(harvester.getPackageName()))))
				.because("every Platform's Harvester passes the shared contract (spec #27)")
				.check(MAIN);
	}
}
