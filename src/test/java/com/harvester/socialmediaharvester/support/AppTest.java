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
import org.springframework.test.context.TestPropertySource;

/**
 * Boots the app in the {@code test} profile on this run's {@link TestSchema}, with {@link TestClock} and the stubs.
 * {@link HarnessReset} puts them and the database back to the same state before every test.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest
// A cold first request (sign-in hashing) can outlast the 5s default on a busy machine.
@AutoConfigureWebTestClient(timeout = "30s")
@ActiveProfiles("test")
// Ranks the test settings above the shell's environment variables, which Spring ranks over profile files (#126).
@TestPropertySource(locations = "classpath:application-test.yml", factory = YamlPropertySourceFactory.class)
@ContextConfiguration(initializers = { TestSchemaInitializer.class, PlatformApiStubInitializer.class })
@Import(TestHarnessConfig.class)
@TestExecutionListeners(listeners = HarnessReset.class, mergeMode = MergeMode.MERGE_WITH_DEFAULTS)
public @interface AppTest {
}
