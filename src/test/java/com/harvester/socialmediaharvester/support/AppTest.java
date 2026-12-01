package com.harvester.socialmediaharvester.support;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestExecutionListeners;
import org.springframework.test.context.TestExecutionListeners.MergeMode;

/**
 * Boots the whole app in the {@code test} profile against {@code harvester_test}
 * (cleaned and migrated once per test run), with a {@code WebTestClient},
 * a controllable {@link TestClock}, a {@link PlatformApiStub} and {@link SignIn} ready.
 * {@link HarnessReset} puts all of them, and the database, back to the same state before every test.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest
@AutoConfigureWebTestClient
@ActiveProfiles("test")
@Import(TestHarnessConfig.class)
@TestExecutionListeners(listeners = HarnessReset.class, mergeMode = MergeMode.MERGE_WITH_DEFAULTS)
public @interface AppTest {
}
