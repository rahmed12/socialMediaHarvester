package com.harvester.socialmediaharvester.architecture;

import static com.tngtech.archunit.base.DescribedPredicate.describe;
import static com.tngtech.archunit.base.DescribedPredicate.not;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.simpleNameStartingWith;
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
import org.springframework.http.ProblemDetail;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.reactive.function.client.WebClient;

import com.harvester.socialmediaharvester.SocialMediaHarvesterApplication;
import com.harvester.socialmediaharvester.client.PlatformLogin;
import com.harvester.socialmediaharvester.config.AppConfig;
import com.harvester.socialmediaharvester.exception.ApiProblems;
import com.harvester.socialmediaharvester.repository.RetentionRepository;
import com.harvester.socialmediaharvester.service.AuthorizationRevoker;
import com.harvester.socialmediaharvester.service.FirstAdminService;
import com.harvester.socialmediaharvester.service.PurgeService;
import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import jakarta.validation.Valid;

/**
 * The mechanical rules of CODING_STANDARDS.md and CODING_STANDARDS_PROJECT_SPECIFIC.md, checked on main code.
 * An exception is a named class here with the reason it may; never widen a rule to let a new class through.
 */
@AnalyzeClasses(packagesOf = SocialMediaHarvesterApplication.class,
		importOptions = ImportOption.DoNotIncludeTests.class)
class CodingRulesTest {

	private static final String ROOT = "com.harvester.socialmediaharvester";
	private static final String CONFIG = ROOT + ".config..";

	@ArchTest
	static final ArchRule timeComesFromTheInjectedClock = noClasses()
			.should().callMethodWhere(describe("a no-argument now() of a java.time type",
					call -> call.getName().equals("now") && call.getTarget().getRawParameterTypes().isEmpty()
							&& isOneOf(call, Instant.class, LocalDate.class, LocalDateTime.class, LocalTime.class,
									OffsetDateTime.class, ZonedDateTime.class)))
			.because("time comes from the injected Clock, so a test can move it");

	@ArchTest
	static final ArchRule onlyAppConfigCreatesTheSystemClock = noClasses()
			.that(not(belongTo(AppConfig.class.getName())))
			.should().callMethodWhere(calling(Clock.class, "system*", name -> name.startsWith("system")))
			.because("config.AppConfig declares the one Clock bean; everything else injects it");

	@ArchTest
	static final ArchRule subscribeOnlyAtALifecycleBoundary = noClasses()
			.that().resideOutsideOfPackage(CONFIG)
			.should().callMethodWhere(calling(Publisher.class, "subscribe", "subscribe"::equals))
			.because("only a lifecycle boundary in config (a timer, a startup job) starts a pipeline; "
					+ "everything else returns its Mono or Flux to the caller");

	@ArchTest
	static final ArchRule blockOnlyOnAThreadTheAppControls = noClasses()
			.that(not(belongTo(FirstAdminService.class.getName())))
			.should().callMethodWhere(calling(Publisher.class, "block*", name -> name.startsWith("block")))
			.because("blocking is allowed only on a thread the app controls: "
					+ "FirstAdminService seeds the first Admin on the startup thread (ADR 0012)");

	@ArchTest
	static final ArchRule settingsAreNotInjectedWithValue = noMembers()
			.should().beAnnotatedWith(Value.class)
			.because("settings are bound with @ConfigurationProperties records, validated at startup");

	@ArchTest
	static final ArchRule settingsAreNotInjectedWithValueParameters = codeUnits()
			.should(be(freeOfParametersAnnotatedWith(Value.class)))
			.because("settings are bound with @ConfigurationProperties records, validated at startup");

	@ArchTest
	static final ArchRule configurationClassesDoNotProxyBeanMethods = classes()
			.that().areAnnotatedWith(Configuration.class)
			.should(have(describe("@Configuration(proxyBeanMethods = false)",
					(JavaClass javaClass) -> !javaClass.getAnnotationOfType(Configuration.class).proxyBeanMethods())))
			.because("no @Bean method calls another, so the CGLIB subclass is only startup cost");

	@ArchTest
	static final ArchRule dependenciesAreInjectedThroughTheConstructor = noFields()
			.should().beAnnotatedWith(Autowired.class)
			.because("constructor injection with final fields lets a test build the class with new");

	@ArchTest
	static final ArchRule typesHaveNoIPrefix = noClasses()
			.should().haveNameMatching(".*[.$]I[A-Z][a-z][^.$]*")
			.because("a type is named for what it is, not for being an interface");

	@ArchTest
	static final ArchRule classesHaveNoImplSuffix = noClasses()
			.should().haveSimpleNameEndingWith("Impl")
			.because("a class is named for what makes it different, not for implementing an interface");

	@ArchTest
	static final ArchRule transactionalMethodsCanBeProxied = methods()
			.that().areAnnotatedWith(Transactional.class)
			.should(be(describe("overridable: neither final nor in a final class", (JavaMethod method) ->
					!method.getModifiers().contains(JavaModifier.FINAL)
							&& !method.getOwner().getModifiers().contains(JavaModifier.FINAL))))
			.allowEmptyShould(true)
			.because("@Transactional works through a class-based proxy, a subclass that overrides the method");

	@ArchTest
	static final ArchRule transactionalClassesCanBeProxied = classes()
			.that().areAnnotatedWith(Transactional.class)
			.should().notHaveModifier(JavaModifier.FINAL)
			.allowEmptyShould(true)
			.because("@Transactional works through a class-based proxy, a subclass of the class");

	@ArchTest
	static final ArchRule jdbcOnlyForFlyway = noClasses()
			.that(not(resideInAPackage(CONFIG).and(simpleNameStartingWith("Flyway"))))
			.should().dependOnClassesThat().resideInAnyPackage(
					"java.sql..", "javax.sql..", "org.springframework.jdbc..")
			.because("the app reaches the database through R2DBC; JDBC is only Flyway's connection");

	@ArchTest
	static final ArchRule settingsRecordsOwnTheirKey = classes()
			.that().areAnnotatedWith(ConfigurationProperties.class)
			.should(have(describe("public static final String PREFIX equal to the annotation's prefix",
					CodingRulesTest::declaresItsPrefix)))
			.because("error messages and tests build keys from PREFIX instead of copying them");

	@ArchTest
	static final ArchRule settingsAreReadThroughBinder = noClasses()
			// EnvironmentProfile reads login variables by name (ADR 0014); FlywayCleanGuard reads Spring's own
			// spring.flyway.url, which no settings record of ours binds.
			.that(not(belongTo(ROOT + ".config.EnvironmentProfile", ROOT + ".config.FlywayCleanGuard")))
			.should().callMethodWhere(calling(PropertyResolver.class, "getProperty",
					name -> name.equals("getProperty") || name.equals("getRequiredProperty")))
			.because("settings are read through a @ConfigurationProperties record or Binder, never env.getProperty");

	@ArchTest
	static final ArchRule requestBodiesAreValidated = methods()
			.should(have(describe("@Valid on every @RequestBody parameter", (JavaCodeUnit method) -> method
					.getParameters().stream()
					.filter(parameter -> parameter.isAnnotatedWith(RequestBody.class))
					.allMatch(parameter -> parameter.isAnnotatedWith(Valid.class)))))
			.because("a request body is validated before it reaches a service");

	@ArchTest
	static final ArchRule everyApiErrorIsBuiltInApiProblems = noClasses()
			.that(not(belongTo(ApiProblems.class.getName())))
			.should().callMethodWhere(calling(ProblemDetail.class, "for*", name -> name.startsWith("for")))
			.because("exception.ApiProblems is the one module that builds an API error");

	@ArchTest
	static final ArchRule everyWebClientComesFromSpringsBuilder = noClasses()
			.should().callMethodWhere(calling(WebClient.class, "create or builder",
					name -> name.equals("create") || name.equals("builder")))
			.because("Spring's WebClient.Builder logs calls through RedactingHttpLogFilter; "
					+ "a WebClient of its own would log whole URLs, tokens included");

	@ArchTest
	static final ArchRule onlyAuthorizationRevokerRevokes = noClasses()
			.that(not(belongTo(AuthorizationRevoker.class.getName())))
			// A Platform Login may call its own revoke: YouTubeLogin withdraws a grant it refused for missing
			// permissions, which never became an Authorization.
			.should().callMethodWhere(calling(PlatformLogin.class, "revoke", "revoke"::equals)
					.and(describe("on another class", call -> !call.getTargetOwner().equals(call.getOriginOwner()))))
			.because("every way an Authorization becomes Revoked wipes its tokens first, in AuthorizationRevoker");

	@ArchTest
	static final ArchRule onlyThePurgeDeletesThroughTheRetentionRepository = noClasses()
			.that(not(belongTo(PurgeService.class.getName(), RetentionRepository.class.getName())))
			.should().dependOnClassesThat().areAssignableTo(RetentionRepository.class)
			.because("retention is one daily purge, service.PurgeService");

	private static boolean isOneOf(JavaMethodCall call, Class<?>... owners) {
		return Arrays.stream(owners).anyMatch(owner -> call.getTargetOwner().isEquivalentTo(owner));
	}

	/** A call to a method of {@code owner} or a subtype whose name passes {@code name}. */
	private static DescribedPredicate<JavaMethodCall> calling(Class<?> owner, String methods, Predicate<String> name) {
		return describe(owner.getSimpleName() + "." + methods,
				call -> call.getTargetOwner().isAssignableTo(owner) && name.test(call.getName()));
	}

	/** The named classes, with their nested, anonymous and local classes. */
	private static DescribedPredicate<JavaClass> belongTo(String... classNames) {
		List<String> names = List.of(classNames);
		return describe("belong to any of " + names, javaClass -> names.stream()
				.anyMatch(name -> javaClass.getName().equals(name) || javaClass.getName().startsWith(name + "$")));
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

	/** The prefix a {@code @ConfigurationProperties} class binds, from either alias of the annotation. */
	static String annotatedPrefix(JavaClass settings) {
		ConfigurationProperties annotation = settings.getAnnotationOfType(ConfigurationProperties.class);
		return annotation.prefix().isEmpty() ? annotation.value() : annotation.prefix();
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
