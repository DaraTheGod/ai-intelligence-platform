package com.aiplatform.support;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/**
 * Prepares the test database before integration tests run:
 * <ol>
 *   <li>Safety check 1: the JDBC URL must be a local {@code *_test} database.</li>
 *   <li>Safety check 2: the connected server must report a {@code *_test} database name.</li>
 *   <li>Wipe it ({@code flyway clean}) and rebuild the schema from our migrations ({@code flyway migrate}).</li>
 * </ol>
 * This runs once per Spring test context (contexts are cached, so normally once per test run).
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestDatabaseConfiguration {

	static final String HELP = """
			Cannot connect to the test database. Check that:
			  1. PostgreSQL is running:      .\\scripts\\start-postgres.ps1 start
			  2. The databases exist:        scripts\\db\\README.md (create-local-databases.sql)
			  3. .env has DB_PASSWORD set:   see .env.example
			""";

	@Bean
	FlywayMigrationStrategy guardedCleanMigrate() {
		return flyway -> {
			DataSource dataSource = flyway.getConfiguration().getDataSource();
			try (Connection connection = dataSource.getConnection()) {
				TestDatabaseSafetyGuard.checkJdbcUrl(connection.getMetaData().getURL());
				TestDatabaseSafetyGuard.checkConnectedDatabaseName(currentDatabase(connection));
			}
			catch (SQLException e) {
				throw new IllegalStateException(HELP + "Cause: " + e.getMessage(), e);
			}
			cleanAndMigrate(flyway);
		};
	}

	private static void cleanAndMigrate(Flyway flyway) {
		flyway.clean();
		flyway.migrate();
	}

	private static String currentDatabase(Connection connection) throws SQLException {
		try (Statement st = connection.createStatement(); ResultSet rs = st.executeQuery("SELECT current_database()")) {
			rs.next();
			return rs.getString(1);
		}
	}
}
