package com.aiplatform.sources.api;

import static org.hamcrest.Matchers.hasItem;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.util.UUID;

import com.aiplatform.sources.SyncRunRepository;
import com.aiplatform.support.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** Admin API (slice 10): authentication, sync control, refusals, identity decisions. No real network calls. */
@IntegrationTest
class AdminApiIT {

	static final RequestPostProcessor ADMIN = httpBasic("test-admin", "test-admin-password-not-a-secret");

	@Autowired
	MockMvc mvc;

	@Autowired
	JdbcClient jdbc;

	@Autowired
	SyncRunRepository runs;

	@BeforeEach
	void clean() {
		jdbc.sql("""
				TRUNCATE sync_run_items, sync_runs, field_claims, model_merge_log, identity_match_candidates, external_ids,
				         source_records, endpoints, model_lineage, model_modalities, model_variants, models CASCADE""").update();
	}

	@Test
	void everyAdminRouteRequiresTheLogin() throws Exception {
		mvc.perform(get("/api/v1/admin/sources")).andExpect(status().isUnauthorized());
		mvc.perform(get("/api/v1/admin/sources").with(httpBasic("test-admin", "wrong-password-123"))).andExpect(status().isUnauthorized());
		mvc.perform(post("/api/v1/admin/sources/openrouter/jobs/models/runs")).andExpect(status().isUnauthorized());
		mvc.perform(get("/api/v1/admin/sources").with(ADMIN))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$[?(@.key == 'artificial_analysis')].reuseStatus", hasItem("link_only")));
	}

	@Test
	void refusedSyncsGiveClearErrors() throws Exception {
		mvc.perform(post("/api/v1/admin/sources/artificial_analysis/jobs/models/runs").with(ADMIN))
			.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SYNC_NOT_ALLOWED"));
		mvc.perform(post("/api/v1/admin/sources/openrouter/jobs/nope/runs").with(ADMIN))
			.andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
	}

	@Test
	void huggingFaceImportStartedFromTheApiIsStillRefusedWithoutApproval() throws Exception {
		String body = mvc.perform(post("/api/v1/admin/sources/huggingface/jobs/models/runs").with(ADMIN))
			.andExpect(status().isAccepted())
			.andExpect(header().exists("Location"))
			.andReturn().getResponse().getContentAsString();
		UUID run = UUID.fromString(body.replaceAll(".*\"runId\":\"([^\"]+)\".*", "$1"));
		long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
		while (!runs.findById(run).orElseThrow().status().isFinished() && System.nanoTime() < deadline) {
			Thread.sleep(25);
		}
		mvc.perform(get("/api/v1/admin/sync-runs/" + run).with(ADMIN))
			.andExpect(jsonPath("$.status").value("FAILED"))
			.andExpect(jsonPath("$.errorSummary").value(org.hamcrest.Matchers.startsWith("NOT_ALLOWED_YET")));
		mvc.perform(get("/api/v1/admin/sync-runs").param("source", "huggingface").with(ADMIN))
			.andExpect(jsonPath("$.totalItems").value(1));
		mvc.perform(get("/api/v1/admin/sync-runs").param("status", "bogus").with(ADMIN)).andExpect(status().isBadRequest());
	}

	@Test
	void identityCandidatesCanBeConfirmedOnceOrRejected() throws Exception {
		UUID a = jdbc.sql("INSERT INTO models (slug, display_name) VALUES ('x/a', 'A') RETURNING id").query(UUID.class).single();
		UUID b = jdbc.sql("INSERT INTO models (slug, display_name) VALUES ('x/b', 'B') RETURNING id").query(UUID.class).single();
		UUID c = jdbc.sql("INSERT INTO models (slug, display_name) VALUES ('x/c', 'C') RETURNING id").query(UUID.class).single();
		UUID ab = jdbc.sql("""
				INSERT INTO identity_match_candidates (model_a_id, model_b_id, reason, evidence)
				VALUES (LEAST(?::uuid, ?::uuid), GREATEST(?::uuid, ?::uuid), 'other', '{"why":"test"}') RETURNING id""")
			.params(a, b, a, b).query(UUID.class).single();
		UUID ac = jdbc.sql("""
				INSERT INTO identity_match_candidates (model_a_id, model_b_id, reason, evidence)
				VALUES (LEAST(?::uuid, ?::uuid), GREATEST(?::uuid, ?::uuid), 'other', '{"why":"test"}') RETURNING id""")
			.params(a, c, a, c).query(UUID.class).single();

		mvc.perform(get("/api/v1/admin/identity-candidates").with(ADMIN)).andExpect(jsonPath("$.length()").value(2));
		mvc.perform(post("/api/v1/admin/identity-candidates/" + ab + "/confirm").with(ADMIN)
				.contentType(MediaType.APPLICATION_JSON).content("{\"note\":\"same model\"}"))
			.andExpect(status().isOk()).andExpect(jsonPath("$.survivorId").exists());
		mvc.perform(post("/api/v1/admin/identity-candidates/" + ab + "/confirm").with(ADMIN))
			.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CANDIDATE_ALREADY_DECIDED"));
		String pending = mvc.perform(get("/api/v1/admin/identity-candidates").with(ADMIN)).andReturn().getResponse().getContentAsString();
		UUID remaining = UUID.fromString(pending.replaceAll("(?s).*?\"id\":\"([^\"]+)\".*", "$1"));
		mvc.perform(post("/api/v1/admin/identity-candidates/" + remaining + "/reject").with(ADMIN)).andExpect(status().isNoContent());
		mvc.perform(get("/api/v1/admin/identity-candidates").param("status", "rejected").with(ADMIN))
			.andExpect(jsonPath("$.length()").value(1));
		mvc.perform(get("/api/v1/admin/identity-candidates").param("status", "all").with(ADMIN))
			.andExpect(jsonPath("$.length()").value(2));
		org.assertj.core.api.Assertions.assertThat(ac).isNotNull();
	}
}
