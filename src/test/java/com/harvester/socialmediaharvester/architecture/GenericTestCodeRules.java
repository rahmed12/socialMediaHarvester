package com.harvester.socialmediaharvester.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

import java.lang.annotation.Annotation;
import java.util.stream.Stream;

import org.springframework.boot.test.context.SpringBootTest;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.lang.ArchRule;

/**
 * The generic coding rules for test code of any Spring Boot app, as an ArchUnit rule library. It imports nothing
 * from this project, so another project can copy it, changing only the package line. Each rule takes the project's
 * own names; a project's {@code @AnalyzeClasses} test over its test classes gives each its own {@code @ArchTest}
 * field, as ProjectTestCodeRulesTest does. GenericCodingRules is its partner for main code.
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
}
