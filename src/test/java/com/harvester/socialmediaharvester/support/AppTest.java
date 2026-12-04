package com.harvester.socialmediaharvester.support;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestExecutionListeners;
import org.springframework.test.context.TestExecutionListeners.MergeMode;

/**
 * Boots the whole app in the {@code test} profile against this run's own {@link TestSchema} in
 * {@code harvester_test} (created and migrated once per test run), with a {@code WebTestClient},
 * a controllable {@link TestClock}, a {@link PlatformApiStub} and {@link SignIn} ready.
 * {@link HarnessReset} puts all of them, and the database, back to the same state before every test.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest
// A cold first request (sign-in hashing, Thymeleaf's first render) can outlast the 5s default on a busy machine.
@AutoConfigureWebTestClient(timeout = "30s")
@ActiveProfiles("test")
@ContextConfiguration(initializers = { TestSchemaInitializer.class, PlatformApiStubInitializer.class })
@Import(TestHarnessConfig.class)
@TestExecutionListeners(listeners = HarnessReset.class, mergeMode = MergeMode.MERGE_WITH_DEFAULTS)
public @interface AppTest {
}
