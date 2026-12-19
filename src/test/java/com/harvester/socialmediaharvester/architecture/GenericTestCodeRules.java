package com.harvester.socialmediaharvester.architecture;

import static com.tngtech.archunit.base.DescribedPredicate.describe;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import java.lang.annotation.Annotation;
import java.util.stream.Stream;

import org.springframework.boot.test.context.SpringBootTest;

import com.tngtech.archunit.core.domain.JavaCall;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.lang.ArchRule;

/**
 * ArchUnit rules for test code of any Spring Boot app, importing nothing from this project so it can be copied.
 * Each rule takes the project's own names; ProjectTestCodeRulesTest gives each its own {@code @ArchTest} field.
 */
public final class GenericTestCodeRules {

	private GenericTestCodeRules() {
	}

	/** Every {@code @SpringBootTest} boots the app through {@code appTest}, the project's one test annotation. */
	public static ArchRule testsBootTheAppOnlyThrough(Class<? extends Annotation> appTest) {
		return classes()
				.that().areMetaAnnotatedWith(SpringBootTest.class).and().areNotAnnotations()
				.should().beAnnotatedWith(appTest)
				.because("@" + appTest.getSimpleName() + " boots the app one way, with the test profile and "
						+ "the test setup every test needs");
	}

	/**
	 * Every test sits in a package that {@code main} also has, except the {@code packagesWithoutMain} (written as
	 * ArchUnit package identifiers, such as {@code "com.example.support.."}) for tests of the code as a whole.
	 */
	public static ArchRule testPackagesMirrorMain(JavaClasses main, String... packagesWithoutMain) {
		return classes()
				.should().resideInAnyPackage(Stream.concat(
						main.stream().map(JavaClass::getPackageName).distinct(),
						Stream.of(packagesWithoutMain))
						.toArray(String[]::new))
				.because("a test sits in the package of the class it tests, so it can reach package-private code "
						+ "and is found next to it");
	}

	/** No test calls a method or constructor its library has deprecated for removal. */
	public static ArchRule testsCallNothingMarkedForRemoval() {
		// javac's -Xlint:removal with -Werror is the documented check, but -Werror fails on every warning, main code's
		// included; this rule fails on removal calls from tests only.
		return noClasses()
				.should().callCodeUnitWhere(describe("the target is deprecated for removal",
						GenericTestCodeRules::targetIsMarkedForRemoval))
				.because("a call to an API marked for removal stops compiling when the library removes it, and "
						+ "its warning buries the warnings that matter");
	}

	/** Tests assert with AssertJ: no class depends on Hamcrest. */
	public static ArchRule testsAssertWithAssertJ() {
		return noClasses()
				.should().dependOnClassesThat().resideInAPackage("org.hamcrest..")
				.because("one assertion library keeps tests reading alike; Hamcrest stays on the classpath only "
						+ "through spring-boot-starter-test");
	}

	private static boolean targetIsMarkedForRemoval(JavaCall<?> call) {
		return call.getTarget().resolveMember().filter(GenericTestCodeRules::isMarkedForRemoval).isPresent();
	}

	private static boolean isMarkedForRemoval(JavaCodeUnit codeUnit) {
		return codeUnit.tryGetAnnotationOfType(Deprecated.class).filter(Deprecated::forRemoval).isPresent();
	}
}
