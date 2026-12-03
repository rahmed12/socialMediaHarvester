package com.harvester.socialmediaharvester.config;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.validation.BindValidationException;
import org.springframework.boot.context.properties.bind.validation.ValidationBindHandler;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.util.StringUtils;
import org.springframework.validation.FieldError;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

/**
 * The environment profiles, one of which is chosen with {@code SPRING_PROFILES_ACTIVE}. The profile decides
 * which database the app uses and whether that database may be wiped: only {@link #TEST}'s own
 * {@code harvester_test} is disposable, named here so a mis-wired YAML file can never make another one wipeable.
 */
enum EnvironmentProfile {

	LOCAL("local", Optional.empty()), DEV("dev", Optional.empty()), PROD("prod", Optional.empty()),
	TEST("test", Optional.of("harvester_test"));

	private static final List<String> LOGIN_KEYS =
			List.of(DatabaseProperties.PREFIX + ".username", DatabaseProperties.PREFIX + ".password");
	private static final Pattern VARIABLE = Pattern.compile("\\$\\{([^}:]+)}");
	private static final Pattern TEST_RUN_SCHEMA = Pattern.compile("test_[a-z0-9]+");

	private final String profileName;
	/** The one database this profile may wipe, if any. */
	private final Optional<String> disposableDatabase;

	EnvironmentProfile(String profileName, Optional<String> disposableDatabase) {
		this.profileName = profileName;
		this.disposableDatabase = disposableDatabase;
	}

	String profileName() {
		return profileName;
	}

	/** Whether the database may be wiped: true only for the test profile's own database. */
	boolean isDisposable(String databaseName) {
		return disposableDatabase.filter(disposable -> disposable.equals(databaseName)).isPresent();
	}

	/**
	 * Whether a schema of the disposable database may be wiped: only a test run's own {@code test_<random id>}
	 * schema, never {@code public} (ADR 0013).
	 */
	boolean isDisposableSchema(String schemaName) {
		return disposableDatabase.isPresent() && schemaName != null && TEST_RUN_SCHEMA.matcher(schemaName).matches();
	}

	/** The profile, if exactly one environment profile is active. */
	static Optional<EnvironmentProfile> theOnlyActive(Environment environment) {
		String[] active = environment.getActiveProfiles();
		return active.length == 1 ? named(active[0]) : Optional.empty();
	}

	/**
	 * The single active profile, once its config file, database settings and login variables are in place.
	 * Stops at the first problem, in that order. Messages name variables, never values.
	 */
	static EnvironmentProfile checkActive(ConfigurableEnvironment environment, ResourceLoader resourceLoader) {
		EnvironmentProfile profile = exactlyOneKnown(environment.getActiveProfiles());
		profile.checkConfigFileExists(resourceLoader);
		profile.checkDatabaseSettings(environment);
		profile.checkLoginVariables(environment);
		return profile;
	}

	private static EnvironmentProfile exactlyOneKnown(String[] active) {
		if (active.length == 0) {
			throw new IllegalStateException("No Spring profile is active. Set SPRING_PROFILES_ACTIVE to "
					+ choices() + " before starting the app.");
		}
		List<String> unknown = Arrays.stream(active).filter(name -> named(name).isEmpty()).toList();
		if (!unknown.isEmpty()) {
			throw new IllegalStateException("Unknown Spring profile " + unknown + ". Set SPRING_PROFILES_ACTIVE to "
					+ choices() + ".");
		}
		if (active.length > 1) {
			throw new IllegalStateException("Only one environment profile may be active, but "
					+ Arrays.toString(active) + " are. Set SPRING_PROFILES_ACTIVE to one of " + choices() + ".");
		}
		return named(active[0]).orElseThrow();
	}

	/** The packaged app has no application-test.yml, so this also refuses the test profile outside the tests. */
	private void checkConfigFileExists(ResourceLoader resourceLoader) {
		if (!resourceLoader.getResource("classpath:" + configFile()).exists()) {
			throw new IllegalStateException("Profile [" + profileName + "] has no " + configFile()
					+ " in this build, so nothing names its database. Set SPRING_PROFILES_ACTIVE to "
					+ choices() + ".");
		}
	}

	private void checkDatabaseSettings(ConfigurableEnvironment environment) {
		try (LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean()) {
			validator.afterPropertiesSet();
			Binder.get(environment).bindOrCreate(DatabaseProperties.PREFIX, Bindable.of(DatabaseProperties.class),
					new ValidationBindHandler(validator));
		}
		catch (BindException failure) {
			throw new IllegalStateException(configFile() + " does not set a valid " + failedProperty(failure)
					+ ", so the app has no database to connect to.");
		}
	}

	private String failedProperty(BindException failure) {
		if (failure.getCause() instanceof BindValidationException invalid
				&& invalid.getValidationErrors().getAllErrors().getFirst() instanceof FieldError field) {
			return DatabaseProperties.PREFIX + "." + field.getField();
		}
		return failure.getName().toString();
	}

	/**
	 * Without its login variable Spring would sign in as the literal "${...}" text and fail with a misleading
	 * authentication error. Logins stay out of {@link DatabaseProperties} and are read as raw text, because only
	 * the text as written shows which variable is behind them.
	 */
	private void checkLoginVariables(ConfigurableEnvironment environment) {
		for (String key : LOGIN_KEYS) {
			Object written = writtenValue(environment, key);
			if (written == null) {
				throw new IllegalStateException(configFile() + " does not set " + key
						+ ", so the app has no database login.");
			}
			Matcher variable = VARIABLE.matcher(written.toString());
			while (variable.find()) {
				if (!StringUtils.hasText(environment.getProperty(variable.group(1)))) {
					throw new IllegalStateException("Environment variable " + variable.group(1) + " is not set. "
							+ configFile() + " reads the database login from it; set it before starting the app.");
				}
			}
		}
	}

	/** The value as written in its source, before any "${...}" in it is filled in. */
	private static Object writtenValue(ConfigurableEnvironment environment, String key) {
		for (PropertySource<?> source : environment.getPropertySources()) {
			Object value = source.getProperty(key);
			if (value != null) {
				return value;
			}
		}
		return null;
	}

	/** The YAML file that names the profile's database. */
	private String configFile() {
		return "application-" + profileName + ".yml";
	}

	private static Optional<EnvironmentProfile> named(String profileName) {
		return Arrays.stream(values()).filter(profile -> profile.profileName.equals(profileName)).findFirst();
	}

	/** The profiles to choose from, for startup messages: "local, dev or prod (tests use the test profile)". */
	private static String choices() {
		String[] names = Arrays.stream(values()).filter(profile -> profile != TEST)
				.map(EnvironmentProfile::profileName).toArray(String[]::new);
		String allButLast = Arrays.stream(names, 0, names.length - 1).collect(Collectors.joining(", "));
		return allButLast + " or " + names[names.length - 1] + " (tests use the " + TEST.profileName + " profile)";
	}
}
