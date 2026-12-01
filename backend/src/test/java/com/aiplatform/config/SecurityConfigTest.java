package com.aiplatform.config;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Unit-level web test (no database): checks the access rules in {@link SecurityConfig}.
 * No controllers exist yet, so an allowed request ends in 404 and a blocked one in 401/403.
 */
@WebMvcTest(controllers = SecurityConfigTest.NoRoutes.class)   // access rules only: no real controllers or database
@Import(SecurityConfig.class)
@EnableConfigurationProperties(AdminProperties.class)
@TestPropertySource(properties = {
		"app.admin.username=test-admin",
		"app.admin.password=test-admin-password-not-a-secret" })
class SecurityConfigTest {

	/** An empty controller, so the test exercises only the security rules. */
	@org.springframework.web.bind.annotation.RestController
	static class NoRoutes {
	}

	@Autowired
	MockMvc mvc;

	@Test
	void adminRouteWithoutCredentialsIsRejected() throws Exception {
		mvc.perform(get("/api/v1/admin/sources")).andExpect(status().isUnauthorized());
	}

	@Test
	void adminRouteWithWrongPasswordIsRejected() throws Exception {
		mvc.perform(get("/api/v1/admin/sources").with(httpBasic("test-admin", "wrong-password-123")))
			.andExpect(status().isUnauthorized());
	}

	@Test
	void adminRouteWithCorrectCredentialsPassesSecurity() throws Exception {
		// 404 = security let it through; there is simply no controller yet.
		mvc.perform(get("/api/v1/admin/sources").with(httpBasic("test-admin", "test-admin-password-not-a-secret")))
			.andExpect(status().isNotFound());
	}

	@Test
	void publicReadRouteNeedsNoLogin() throws Exception {
		mvc.perform(get("/api/v1/models")).andExpect(status().isNotFound());
	}

	@Test
	void nonGetOnPublicRouteIsDenied() throws Exception {
		mvc.perform(post("/api/v1/models")).andExpect(status().is4xxClientError());
	}

	@Test
	void unknownPathsAreDeniedByDefault() throws Exception {
		mvc.perform(get("/some/other/path")).andExpect(status().is4xxClientError());
	}
}
