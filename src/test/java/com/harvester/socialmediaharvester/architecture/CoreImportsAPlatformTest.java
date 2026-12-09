package com.harvester.socialmediaharvester.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.harvester.socialmediaharvester.platform.youtube.YouTubePlatform;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.EvaluationResult;

/** The rule that keeps Platforms plug-ins really fails when a core class names a Platform package. */
class CoreImportsAPlatformTest {

	/** Stands in for a core class that reaches into the YouTube plug-in instead of going through the registry. */
	static class CoreClassNamingYouTube {
		YouTubePlatform youTube;
	}

	@Test
	void aCoreClassImportingAPlatformPackageFailsTheArchitectureTest() {
		JavaClasses classes = new ClassFileImporter()
				.importClasses(CoreClassNamingYouTube.class, YouTubePlatform.class);

		EvaluationResult result = LayerBoundariesTest.coreNeverImportsAPlatformPackage.evaluate(classes);

		assertThat(result.hasViolation()).isTrue();
		assertThat(result.getFailureReport().toString()).contains(CoreClassNamingYouTube.class.getSimpleName());
	}
}
