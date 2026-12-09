package com.harvester.socialmediaharvester.architecture;

import static com.tngtech.archunit.base.DescribedPredicate.describe;
import static com.tngtech.archunit.base.DescribedPredicate.not;
import static com.tngtech.archunit.lang.conditions.ArchConditions.be;
import static com.tngtech.archunit.lang.conditions.ArchConditions.have;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.codeUnits;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMembers;

import java.lang.annotation.Annotation;
import java.lang.reflect.Field;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

import org.reactivestreams.Publisher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.PropertyResolver;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.reactive.function.client.WebClient;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import jakarta.validation.Valid;

/**
 * The generic coding rules for main code of any Spring Boot WebFlux app, as an ArchUnit rule library. It imports
 * nothing from this project, so another project can copy it, changing only the package line.
 * GenericTestCodeRules is its partner for test code.
 *
 * <p>A project switches the rules on from its own {@code @AnalyzeClasses} test: the fields below with
 * {@code @ArchTest static final ArchTests generic = ArchTests.in(GenericCodingRules.class);}, and each method,
 * which takes the project's named exceptions, with its own {@code @ArchTest} field. ProjectCodingRulesTest does both.
 */
public final class GenericCodingRules {

	private GenericCodingRules() {
	}

	// Testability: a test controls time and builds a class with new.

	@ArchTest
	public static final ArchRule timeComesFromTheInjectedClock = noClasses()
			.should().callMethodWhere(describe("a no-argument now() of a java.time type",
					call -> call.getName().equals("now") && call.getTarget().getRawParameterTypes().isEmpty()
							&& isOneOf(call, Instant.class, LocalDate.class, LocalDateTime.class, LocalTime.class,
									OffsetDateTime.class, ZonedDateTime.class)))
			.because("time comes from the injected Clock, so a test can move it");

	@ArchTest
	public static final ArchRule dependenciesAreInjectedThroughTheConstructor = noFields()
			.should().beAnnotatedWith(Autowired.class)
			.because("constructor injection with final fields lets a test build the class with new");

	// Settings: bound and validated at startup, each key written once.

	@ArchTest
	public static final ArchRule settingsAreNotInjectedWithValue = noMembers()
			.should().beAnnotatedWith(Value.class)
			.because("settings are bound with @ConfigurationProperties records, validated at startup");

	@ArchTest
	public static final ArchRule settingsAreNotInjectedWithValueParameters = codeUnits()
			.should(be(freeOfParametersAnnotatedWith(Value.class)))
			.because("settings are bound with @ConfigurationProperties records, validated at startup");

	@ArchTest
	public static final ArchRule settingsRecordsOwnTheirKey = classes()
			.that().areAnnotatedWith(ConfigurationProperties.class)
			.should(have(describe("public static final String PREFIX equal to the annotation's prefix",
					GenericCodingRules::declaresItsPrefix)))
			.because("error messages and tests build keys from PREFIX instead of copying them");

	// Spring traps that compile but silently do nothing.

	@ArchTest
	public static final ArchRule transactionalMethodsCanBeProxied = methods()
			.that().areAnnotatedWith(Transactional.class)
			.should(be(describe("overridable: neither final nor in a final class", (JavaMethod method) ->
					!method.getModifiers().contains(JavaModifier.FINAL)
							&& !method.getOwner().getModifiers().contains(JavaModifier.FINAL))))
			.allowEmptyShould(true)
			.because("@Transactional works through a class-based proxy, a subclass that overrides the method");

	@ArchTest
	public static final ArchRule transactionalClassesCanBeProxied = classes()
			.that().areAnnotatedWith(Transactional.class)
			.should().notHaveModifier(JavaModifier.FINAL)
			.allowEmptyShould(true)
			.because("@Transactional works through a class-based proxy, a subclass of the class");

	@ArchTest
	public static final ArchRule requestBodiesAreValidated = methods()
			.should(have(describe("@Valid on every @RequestBody parameter", (JavaCodeUnit method) -> method
					.getParameters().stream()
					.filter(parameter -> parameter.isAnnotatedWith(RequestBody.class))
					.allMatch(parameter -> parameter.isAnnotatedWith(Valid.class)))))
			.because("a request body is validated before it reaches a service");

	@ArchTest
	public static final ArchRule everyWebClientComesFromSpringsBuilder = noClasses()
			.should().callMethodWhere(calling(WebClient.class, "create or builder",
					name -> name.equals("create") || name.equals("builder")))
			.because("Spring's WebClient.Builder carries the filters every outbound call needs, "
					+ "such as redacted logging; a WebClient built by hand skips them");

	@ArchTest
	public static final ArchRule configurationClassesDoNotProxyBeanMethods = classes()
			.that().areAnnotatedWith(Configuration.class)
			.should(have(describe("@Configuration(proxyBeanMethods = false)",
					(JavaClass javaClass) -> !javaClass.getAnnotationOfType(Configuration.class).proxyBeanMethods())))
			.because("no @Bean method calls another, so the CGLIB subclass is only startup cost");

	// Naming.

	@ArchTest
	public static final ArchRule typesHaveNoIPrefix = noClasses()
			.should().haveNameMatching(".*[.$]I[A-Z][a-z][^.$]*")
			.because("a type is named for what it is, not for being an interface");

	@ArchTest
	public static final ArchRule classesHaveNoImplSuffix = noClasses()
			.should().haveSimpleNameEndingWith("Impl")
			.because("a class is named for what makes it different, not for implementing an interface");

	// Rules that need the project's named exceptions.

	/** Only {@code clockConfig}, the class declaring the one Clock bean, calls {@code Clock.system*}. */
	public static ArchRule onlyCreatesTheSystemClock(String clockConfig) {
		return noClasses()
				.that(not(belongTo(clockConfig)))
				.should().callMethodWhere(calling(Clock.class, "system*", name -> name.startsWith("system")))
				.because("one @Bean declares the Clock; everything else injects it");
	}

	/** Only classes in {@code lifecyclePackage} (timers, startup jobs) call {@code subscribe}. */
	public static ArchRule subscribeOnlyIn(String lifecyclePackage) {
		return noClasses()
				.that().resideOutsideOfPackage(lifecyclePackage)
				.should().callMethodWhere(calling(Publisher.class, "subscribe", "subscribe"::equals))
				.because("only a lifecycle boundary (a timer, a startup job) starts a pipeline; "
						+ "everything else returns its Mono or Flux to the caller");
	}

	/** Only the named classes, each running on a thread the app controls, call {@code block*}. */
	public static ArchRule blockOnlyIn(String... classNames) {
		return noClasses()
				.that(not(belongTo(classNames)))
				.should().callMethodWhere(calling(Publisher.class, "block*", name -> name.startsWith("block")))
				.because("blocking freezes a reactive thread; it is allowed only on a thread the app controls");
	}

	/** Only the named classes read the Environment directly; they read keys no settings record binds. */
	public static ArchRule settingsAreReadThroughBinderExceptIn(String... classNames) {
		return noClasses()
				.that(not(belongTo(classNames)))
				.should().callMethodWhere(calling(PropertyResolver.class, "getProperty",
						name -> name.equals("getProperty") || name.equals("getRequiredProperty")))
				.because("settings are read through a @ConfigurationProperties record or Binder, "
						+ "never env.getProperty");
	}

	/** Only {@code migrationClasses} use JDBC; the app reaches its database through R2DBC. */
	public static ArchRule jdbcOnlyIn(DescribedPredicate<? super JavaClass> migrationClasses) {
		return noClasses()
				.that(not(migrationClasses))
				.should().dependOnClassesThat().resideInAnyPackage(
						"java.sql..", "javax.sql..", "org.springframework.jdbc..")
				.because("the app reaches the database through R2DBC; JDBC is only the migration tool's connection");
	}

	// Building blocks, also for a project's own rules.

	/** A call to a method of {@code owner} or a subtype whose name passes {@code name}. */
	public static DescribedPredicate<JavaMethodCall> calling(Class<?> owner, String methods,
			Predicate<String> name) {
		return describe(owner.getSimpleName() + "." + methods,
				call -> call.getTargetOwner().isAssignableTo(owner) && name.test(call.getName()));
	}

	/** The named classes, with their nested, anonymous and local classes. */
	public static DescribedPredicate<JavaClass> belongTo(String... classNames) {
		List<String> names = List.of(classNames);
		return describe("belong to any of " + names, javaClass -> names.stream()
				.anyMatch(name -> javaClass.getName().equals(name) || javaClass.getName().startsWith(name + "$")));
	}

	/** The prefix a {@code @ConfigurationProperties} class binds, from either alias of the annotation. */
	public static String annotatedPrefix(JavaClass settings) {
		ConfigurationProperties annotation = settings.getAnnotationOfType(ConfigurationProperties.class);
		return annotation.prefix().isEmpty() ? annotation.value() : annotation.prefix();
	}

	private static boolean isOneOf(JavaMethodCall call, Class<?>... owners) {
		return Arrays.stream(owners).anyMatch(owner -> call.getTargetOwner().isEquivalentTo(owner));
	}

	private static DescribedPredicate<JavaCodeUnit> freeOfParametersAnnotatedWith(
			Class<? extends Annotation> annotation) {
		return describe("free of parameters annotated with @" + annotation.getSimpleName(),
				codeUnit -> codeUnit.getParameters().stream().noneMatch(p -> p.isAnnotatedWith(annotation)));
	}

	private static boolean declaresItsPrefix(JavaClass settings) {
		String annotated = annotatedPrefix(settings);
		return settings.tryGetField("PREFIX")
				.filter(field -> field.getModifiers().containsAll(
						Set.of(JavaModifier.PUBLIC, JavaModifier.STATIC, JavaModifier.FINAL)))
				.filter(field -> field.getRawType().isEquivalentTo(String.class))
				.map(field -> annotated.equals(prefixOf(settings)))
				.orElse(false);
	}

	private static String prefixOf(JavaClass settings) {
		try {
			Field field = settings.reflect().getDeclaredField("PREFIX");
			field.setAccessible(true);
			return (String) field.get(null);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException("Cannot read " + settings.getName() + ".PREFIX", e);
		}
	}
}
