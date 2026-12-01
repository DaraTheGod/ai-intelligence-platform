package com.aiplatform.support;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aiplatform.support.TestDatabaseSafetyGuard.UnsafeTestDatabaseException;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/** Unit test (no database needed): proves the P-13 safety guard accepts and refuses the right targets. */
class TestDatabaseSafetyGuardTest {

	@ParameterizedTest
	@ValueSource(strings = {
			"jdbc:postgresql://localhost:5432/aiplatform_test",
			"jdbc:postgresql://localhost/aiplatform_test",
			"jdbc:postgresql://127.0.0.1:5432/aiplatform_test",
			"jdbc:postgresql://[::1]:5432/aiplatform_test",
			"jdbc:postgresql://LOCALHOST:5432/aiplatform_test?sslmode=disable" })
	void acceptsLocalTestDatabases(String url) {
		assertThatCode(() -> TestDatabaseSafetyGuard.checkJdbcUrl(url)).doesNotThrowAnyException();
	}

	@ParameterizedTest
	@ValueSource(strings = {
			"jdbc:postgresql://localhost:5432/aiplatform",            // the dev database
			"jdbc:postgresql://localhost:5432/employees",             // the owner's other database
			"jdbc:postgresql://localhost:5432/postgres",
			"jdbc:postgresql://localhost:5432/_test",                 // suffix only, no real name
			"jdbc:postgresql://localhost:5432/aiplatform_test_backup",// suffix not at the end
			"jdbc:postgresql://localhost:5432/aiplatform_TEST",       // case-sensitive
			"jdbc:postgresql://db.example.com:5432/aiplatform_test",  // remote host
			"jdbc:postgresql://192.168.1.10:5432/aiplatform_test",    // LAN host
			"jdbc:postgresql://localhost,remote:5432/aiplatform_test",// multi-host failover
			"jdbc:postgresql://localhost:5432",                       // no database
			"jdbc:mysql://localhost:3306/aiplatform_test" })           // not PostgreSQL
	void refusesEverythingElse(String url) {
		assertThatThrownBy(() -> TestDatabaseSafetyGuard.checkJdbcUrl(url))
			.isInstanceOf(UnsafeTestDatabaseException.class)
			.hasMessageStartingWith("TEST DATABASE SAFETY CHECK FAILED");
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = { "aiplatform", "employees", "aiplatform_test2" })
	void connectedNameMustEndWithTestSuffix(String name) {
		assertThatThrownBy(() -> TestDatabaseSafetyGuard.checkConnectedDatabaseName(name))
			.isInstanceOf(UnsafeTestDatabaseException.class);
	}

	@ParameterizedTest
	@ValueSource(strings = { "aiplatform_test", "x_test" })
	void connectedNameAccepted(String name) {
		assertThatCode(() -> TestDatabaseSafetyGuard.checkConnectedDatabaseName(name)).doesNotThrowAnyException();
	}
}
