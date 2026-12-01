package com.aiplatform.support;

import java.net.URI;
import java.util.Locale;
import java.util.Set;

/**
 * Safety check for the test database (decision P-13, DECISIONS.md #31).
 * <p>
 * Integration tests wipe and rebuild their database. Before that may happen, this guard checks that
 * the target is a <b>local</b> database whose name <b>ends with {@code _test}</b>. Anything else
 * (e.g. {@code aiplatform}, {@code employees}, or a remote host) is refused with an exception.
 * <p>
 * The check runs twice: on the JDBC URL before connecting ({@link #checkJdbcUrl}), and on the name
 * the server itself reports after connecting ({@link #checkConnectedDatabaseName}). This means a URL
 * trick cannot slip past it.
 */
public final class TestDatabaseSafetyGuard {

	static final String REQUIRED_SUFFIX = "_test";
	static final Set<String> LOCAL_HOSTS = Set.of("localhost", "127.0.0.1", "::1", "[::1]");
	private static final String PREFIX = "jdbc:postgresql://";

	private TestDatabaseSafetyGuard() {
	}

	/** Throws {@link UnsafeTestDatabaseException} unless the URL points to a local {@code *_test} database. */
	public static void checkJdbcUrl(String jdbcUrl) {
		if (jdbcUrl == null || !jdbcUrl.startsWith(PREFIX)) {
			throw new UnsafeTestDatabaseException("Not a PostgreSQL JDBC URL (expected " + PREFIX + "...)");
		}
		String rest = jdbcUrl.substring(PREFIX.length());
		int slash = rest.indexOf('/');
		if (slash < 0) {
			throw new UnsafeTestDatabaseException("JDBC URL has no database name");
		}
		String hostPart = rest.substring(0, slash);
		if (hostPart.contains(",")) {
			throw new UnsafeTestDatabaseException("Multiple hosts are not allowed for the test database");
		}
		String host = hostOf(hostPart);
		if (!LOCAL_HOSTS.contains(host.toLowerCase(Locale.ROOT))) {
			throw new UnsafeTestDatabaseException("Test database host must be local, got: " + host);
		}
		String dbAndParams = rest.substring(slash + 1);
		int q = dbAndParams.indexOf('?');
		String database = q >= 0 ? dbAndParams.substring(0, q) : dbAndParams;
		checkDatabaseName(database);
	}

	/** Second check, using the name reported by the server ({@code SELECT current_database()}). */
	public static void checkConnectedDatabaseName(String currentDatabase) {
		checkDatabaseName(currentDatabase);
	}

	private static void checkDatabaseName(String database) {
		if (database == null || database.isBlank()) {
			throw new UnsafeTestDatabaseException("Test database name is empty");
		}
		// Exact, case-sensitive suffix: PostgreSQL database names are case-sensitive when quoted.
		if (!database.endsWith(REQUIRED_SUFFIX) || database.equals(REQUIRED_SUFFIX)) {
			throw new UnsafeTestDatabaseException(
					"Refusing to use database '" + database + "' for tests: name must end with '" + REQUIRED_SUFFIX + "'");
		}
	}

	private static String hostOf(String hostPart) {
		// IPv6 literal like [::1]:5432
		if (hostPart.startsWith("[")) {
			int end = hostPart.indexOf(']');
			return end > 0 ? hostPart.substring(0, end + 1) : hostPart;
		}
		// Use URI parsing for host:port; fall back to the raw part.
		URI uri = URI.create("x://" + hostPart);
		return uri.getHost() != null ? uri.getHost() : hostPart;
	}

	/** Raised when tests are pointed at a database they must not touch. */
	public static final class UnsafeTestDatabaseException extends IllegalStateException {
		UnsafeTestDatabaseException(String message) {
			super("TEST DATABASE SAFETY CHECK FAILED: " + message);
		}
	}
}
