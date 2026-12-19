package com.harvester.socialmediaharvester.architecture;

import static com.tngtech.archunit.base.DescribedPredicate.describe;
import static com.tngtech.archunit.lang.conditions.ArchConditions.have;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

import java.util.Set;
import java.util.stream.Collectors;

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

/**
 * The mechanical rules for test code: the generic rules of {@link GenericTestCodeRules} with this project's names,
 * then the rule only this project has, that every Platform's Harvester runs the shared contract.
 */
@AnalyzeClasses(packagesOf = SocialMediaHarvesterApplication.class,
		importOptions = ImportOption.OnlyIncludeTests.class)
class ProjectTestCodeRulesTest {

	private static final String ROOT = "com.harvester.socialmediaharvester";

	private static final JavaClasses MAIN = new ClassFileImporter()
			.withImportOption(new ImportOption.DoNotIncludeTests())
			.importPackagesOf(SocialMediaHarvesterApplication.class);

	// @AppTest gives this run's own schema and the harness reset.
	@ArchTest
	static final ArchRule testsBootTheAppOnlyAsAnAppTest = GenericTestCodeRules.testsBootTheAppOnlyThrough(
			AppTest.class);

	// architecture, smoke and support test the app as a whole, so they have no main package.
	@ArchTest
	static final ArchRule testPackagesMirrorMain = GenericTestCodeRules.testPackagesMirrorMain(MAIN,
			ROOT + ".architecture..", ROOT + ".smoke..", ROOT + ".support..");

	@ArchTest
	static final ArchRule testsCallNothingMarkedForRemoval = GenericTestCodeRules.testsCallNothingMarkedForRemoval();

	@ArchTest
	static final ArchRule testsAssertWithAssertJ = GenericTestCodeRules.testsAssertWithAssertJ();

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
