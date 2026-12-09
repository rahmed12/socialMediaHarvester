package com.harvester.socialmediaharvester.architecture;

import static com.harvester.socialmediaharvester.architecture.GenericCodingRules.belongTo;
import static com.harvester.socialmediaharvester.architecture.GenericCodingRules.calling;
import static com.tngtech.archunit.base.DescribedPredicate.describe;
import static com.tngtech.archunit.base.DescribedPredicate.not;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.simpleNameStartingWith;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.springframework.http.ProblemDetail;

import com.harvester.socialmediaharvester.SocialMediaHarvesterApplication;
import com.harvester.socialmediaharvester.client.PlatformLogin;
import com.harvester.socialmediaharvester.config.AppConfig;
import com.harvester.socialmediaharvester.exception.ApiProblems;
import com.harvester.socialmediaharvester.repository.RetentionRepository;
import com.harvester.socialmediaharvester.service.AuthorizationRevoker;
import com.harvester.socialmediaharvester.service.FirstAdminService;
import com.harvester.socialmediaharvester.service.PurgeService;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.junit.ArchTests;
import com.tngtech.archunit.lang.ArchRule;

/**
 * CODING_STANDARDS.md's mechanical rules on main code: {@link GenericCodingRules} with our exceptions, plus our own.
 * An exception is a named class here with the reason it may; never widen a rule to let a new class through.
 */
@AnalyzeClasses(packagesOf = SocialMediaHarvesterApplication.class,
		importOptions = ImportOption.DoNotIncludeTests.class)
class ProjectCodingRulesTest {

	private static final String ROOT = "com.harvester.socialmediaharvester";
	private static final String CONFIG = ROOT + ".config..";

	@ArchTest
	static final ArchTests generic = ArchTests.in(GenericCodingRules.class);

	// The generic rules that take this project's exceptions.

	@ArchTest
	static final ArchRule onlyAppConfigCreatesTheSystemClock =
			GenericCodingRules.onlyCreatesTheSystemClock(AppConfig.class.getName());

	@ArchTest
	static final ArchRule subscribeOnlyAtALifecycleBoundary = GenericCodingRules.subscribeOnlyIn(CONFIG);

	// FirstAdminService seeds the first Admin on the startup thread (ADR 0012).
	@ArchTest
	static final ArchRule blockOnlyOnAThreadTheAppControls =
			GenericCodingRules.blockOnlyIn(FirstAdminService.class.getName());

	// EnvironmentProfile reads login variables by name (ADR 0014); FlywayCleanGuard reads Spring's own
	// spring.flyway.url, which no settings record of ours binds. Both are package-private, hence the names.
	@ArchTest
	static final ArchRule settingsAreReadThroughBinder = GenericCodingRules.settingsAreReadThroughBinderExceptIn(
			ROOT + ".config.EnvironmentProfile", ROOT + ".config.FlywayCleanGuard");

	@ArchTest
	static final ArchRule jdbcOnlyForFlyway = GenericCodingRules.jdbcOnlyIn(
			resideInAPackage(CONFIG).and(simpleNameStartingWith("Flyway")));

	// This project's rules: one module owns each sensitive action.

	@ArchTest
	static final ArchRule everyApiErrorIsBuiltInApiProblems = noClasses()
			.that(not(belongTo(ApiProblems.class.getName())))
			.should().callMethodWhere(calling(ProblemDetail.class, "for*", name -> name.startsWith("for")))
			.because("exception.ApiProblems is the one module that builds an API error");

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

	// Comments keep to a line or two (CODING_STANDARDS.md, Comments); read from source, which bytecode drops.

	@Test
	void noJavaCommentIsOverTheLimit() {
		assertThat(CommentLengthRules.javaViolationsUnder(Path.of("src/main/java"), Path.of("src/test/java")))
				.as("Java comments over the limit").isEmpty();
	}

	@Test
	void noYamlCommentIsOverTheLimit() {
		assertThat(CommentLengthRules.yamlViolationsUnder(Path.of("src/main/resources"), Path.of("src/test/resources")))
				.as("YAML comments over the limit").isEmpty();
	}
}
