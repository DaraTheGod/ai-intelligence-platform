package com.aiplatform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiplatform.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Integration test (needs local PostgreSQL with aiplatform_test).
 * Proves: the whole app starts, it is connected to the guarded test database, and health is UP.
 */
@IntegrationTest
class PlatformApplicationIT {

	@Autowired
	MockMvc mvc;

	@Autowired
	JdbcClient jdbc;

	@Test
	void connectedToTheTestDatabaseOnly() {
		String db = jdbc.sql("SELECT current_database()").query(String.class).single();
		assertThat(db).isEqualTo("aiplatform_test");
	}

	@Test
	void healthIsUp() throws Exception {
		mvc.perform(get("/actuator/health"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("UP"));
	}

	@Test
	void openApiDescriptionIsServed() throws Exception {
		mvc.perform(get("/v3/api-docs")).andExpect(status().isOk());
	}
}
