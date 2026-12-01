package com.aiplatform.identity;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;

import com.aiplatform.sources.SyncOrchestrator;
import com.aiplatform.sources.SyncRunRepository;
import com.aiplatform.sources.SyncRunRepository.SyncRun;
import com.aiplatform.sources.SyncStatus;
import com.aiplatform.support.IntegrationTest;
import com.github.tomakehurst.wiremock.WireMockServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Identity rules (P-12) end to end with a fake OpenRouter AND a fake Hugging Face Hub:
 * explicit reference, exact slug, conflicting exact slug, similar names (suggestion only), lineage,
 * ORDER INDEPENDENCE, owner-confirmed merge and rejection.
 */
@IntegrationTest
public class IdentityResolutionIT {

	static final WireMockServer FAKE = new WireMockServer(options().dynamicPort().bindAddress("127.0.0.1"));
	static {
		FAKE.start();
	}

	@DynamicPropertySource
	static void props(DynamicPropertyRegistry r) {
		r.add("app.sources.openrouter.base-url", () -> FAKE.baseUrl() + "/or/api/v1");
		r.add("app.sources.huggingface.base-url", () -> FAKE.baseUrl() + "/hf/api");
		r.add("app.sources.huggingface.organizations", () -> "Qwen,LiquidAI,mistralai,conflict");
		r.add("app.sources.huggingface.pipeline-tags", () -> "text-generation");
		r.add("app.sources.huggingface.import-approved", () -> "true");
		r.add("app.sources.huggingface.min-downloads", () -> "0");   // identity rules only: no download threshold
		r.add("app.http.initial-backoff", () -> "10ms");
	}

	@AfterAll
	static void stop() {
		FAKE.stop();
	}

	public static String orModel(String id, String name, String hf) {
		return """
				{"id":"%s","canonical_slug":"%s-20260101","name":"%s","description":"d","context_length":32768,
				 "architecture":{"input_modalities":["text"],"output_modalities":["text"]},
				 "pricing":{"prompt":"0.000001","completion":"0.000002"},"hugging_face_id":"%s",
				 "links":{"details":"/api/v1/models/%s-20260101/endpoints"}}""".formatted(id, id, name, hf, id);
	}

	public static String hfRepo(String id, String tags) {
		return """
				{"id":"%s","cardData":{"license":"apache-2.0"},"tags":[%s],"pipeline_tag":"text-generation",
				 "gated":false,"safetensors":{"total":1000000},"sha":"abc","createdAt":"2026-01-01T00:00:00.000Z",
				 "lastModified":"2026-02-01T00:00:00.000Z"}""".formatted(id, tags);
	}

	static final String OR_MODELS = "{\"data\":[" + String.join(",",
			orModel("qwen/qwen3-14b", "Qwen: Qwen3 14B", ""),                          // exact slug with HF
			orModel("liquid/lfm-3-1.7b", "LiquidAI: LFM3-1.7B", "LiquidAI/LFM3-1.7B"),   // explicit reference
			orModel("mistralai/mistral-7b-instruct", "Mistral: 7B Instruct", ""),        // similar name only
			orModel("conflict/model-x", "Conflict: X", "conflict/other-repo"))           // exact slug but names another repo
			+ "],\"links\":{\"next\":null}}";

	@Autowired
	SyncOrchestrator orchestrator;

	@Autowired
	SyncRunRepository runs;

	@Autowired
	ModelMergeService merges;

	@Autowired
	JdbcClient jdbc;

	@BeforeEach
	void reset() {
		jdbc.sql("""
				TRUNCATE sync_run_items, sync_runs, endpoint_prices, field_claims, model_merge_log, identity_match_candidates,
				         external_ids, source_records, endpoints, model_lineage, model_modalities, model_variants, models,
				         providers, organizations CASCADE""").update();
		FAKE.resetAll();
		FAKE.stubFor(get(urlEqualTo("/or/api/v1/models?output_modalities=all")).willReturn(json(OR_MODELS)));
		FAKE.stubFor(get(urlPathEqualTo("/hf/api/models")).atPriority(10).willReturn(json("[]")));
		hf("Qwen", hfRepo("Qwen/Qwen3-14B", "\"license:apache-2.0\",\"base_model:Qwen/Qwen3-14B-Base\",\"base_model:finetune:Qwen/Qwen3-14B-Base\"")
				+ "," + hfRepo("Qwen/Qwen3-14B-Base", "\"license:apache-2.0\""));
		hf("LiquidAI", hfRepo("LiquidAI/LFM3-1.7B", ""));
		hf("mistralai", hfRepo("mistralai/Mistral-7B-Instruct-v0.3", ""));
		hf("conflict", hfRepo("conflict/model-x", ""));
	}

	public static com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder json(String body) {
		return aResponse().withStatus(200).withHeader("Content-Type", "application/json").withBody(body);
	}

	void hf(String author, String reposCsv) {
		FAKE.stubFor(get(urlPathEqualTo("/hf/api/models")).atPriority(1).withQueryParam("author", equalTo(author))
			.willReturn(json("[" + reposCsv + "]")));
	}

	SyncRun run(String source, String job) throws InterruptedException {
		UUID id = orchestrator.start(source, job, false, false);
		long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
		while (System.nanoTime() < deadline) {
			SyncRun r = runs.findById(id).orElseThrow();
			if (r.status().isFinished()) {
				assertThat(r.status()).as(source + "/" + job + " " + r.errorSummary()).isIn(SyncStatus.SUCCEEDED);
				return r;
			}
			Thread.sleep(25);
		}
		throw new AssertionError("run did not finish");
	}

	/** Each model as the sorted set of identifiers that point to it (slug-independent). */
	TreeSet<String> grouping() {
		return new TreeSet<>(jdbc.sql("""
				SELECT string_agg(k, ' + ' ORDER BY k) FROM (
				  SELECT COALESCE(x.model_id, v.model_id) AS model_id, s.source_key || ':' || x.id_type || ':' || x.external_id_normalized AS k
				  FROM external_ids x JOIN sources s ON s.id = x.source_id LEFT JOIN model_variants v ON v.id = x.model_variant_id
				  WHERE x.id_type IN ('openrouter_model_id', 'hf_repo_id')) t
				GROUP BY model_id""").query(String.class).list());
	}

	TreeSet<String> candidatePairs() {
		return new TreeSet<>(jdbc.sql("""
				SELECT c.reason || ' : ' || LEAST(a.n, b.n) || ' <> ' || GREATEST(a.n, b.n) FROM identity_match_candidates c
				JOIN LATERAL (SELECT string_agg(x.external_id_normalized, ',' ORDER BY 1) n FROM external_ids x
				  LEFT JOIN model_variants v ON v.id = x.model_variant_id WHERE COALESCE(x.model_id, v.model_id) = c.model_a_id
				  AND x.id_type IN ('openrouter_model_id','hf_repo_id')) a ON true
				JOIN LATERAL (SELECT string_agg(x.external_id_normalized, ',' ORDER BY 1) n FROM external_ids x
				  LEFT JOIN model_variants v ON v.id = x.model_variant_id WHERE COALESCE(x.model_id, v.model_id) = c.model_b_id
				  AND x.id_type IN ('openrouter_model_id','hf_repo_id')) b ON true""").query(String.class).list());
	}

	UUID modelOfSlug(String slug) {
		return jdbc.sql("SELECT id FROM models WHERE slug = ?").param(slug).query(UUID.class).single();
	}

	String method(String idType, String normalized) {
		return jdbc.sql("SELECT match_method FROM external_ids WHERE id_type = ? AND external_id_normalized = ?")
			.params(idType, normalized).query(String.class).single();
	}

	// ------------------------------------------------------------------ tests

	@Test
	void rulesProduceTheExpectedIdentities() throws Exception {
		run("openrouter", "models");
		run("huggingface", "models");

		// Exact slug, no conflict → one model with both sources.
		assertThat(grouping()).contains("huggingface:hf_repo_id:qwen/qwen3-14b + openrouter:openrouter_model_id:qwen/qwen3-14b");
		assertThat(method("hf_repo_id", "qwen/qwen3-14b")).isEqualTo("exact_slug");
		// Explicit reference → one model, OpenRouter's slug kept.
		assertThat(grouping()).contains("huggingface:hf_repo_id:liquidai/lfm3-1.7b + openrouter:openrouter_model_id:liquid/lfm-3-1.7b");
		assertThat(method("hf_repo_id", "liquidai/lfm3-1.7b")).isEqualTo("explicit_reference");
		assertThat(jdbc.sql("SELECT count(*) FROM models WHERE slug LIKE 'liquid%'").query(Integer.class).single()).isEqualTo(1);
		// Base and instruct are separate models linked by lineage (#36).
		assertThat(jdbc.sql("""
				SELECT relation FROM model_lineage WHERE child_model_id = ? AND parent_model_id = ?""")
			.params(modelOfSlug("qwen/qwen3-14b"), modelOfSlug("qwen/qwen3-14b-base")).query(String.class).single()).isEqualTo("finetune");
		// Similar names → two models + a PENDING suggestion; conflicting exact slug → two models + a suggestion.
		assertThat(candidatePairs()).containsExactlyInAnyOrder(
				"exact_slug_with_conflict : conflict/model-x <> conflict/model-x",
				"similar_name_same_creator : mistralai/mistral-7b-instruct <> mistralai/mistral-7b-instruct-v0.3");
		assertThat(jdbc.sql("SELECT count(*) FROM identity_match_candidates WHERE status <> 'pending'").query(Integer.class).single()).isZero();
		// Openness observed from the public, non-gated weights.
		assertThat(jdbc.sql("SELECT openness_status FROM models WHERE slug = 'qwen/qwen3-14b'").query(String.class).single())
			.isEqualTo("open_weights");
		// README text is never copied: no Hugging Face description is stored.
		assertThat(jdbc.sql("SELECT count(*) FROM models WHERE slug = 'qwen/qwen3-14b-base' AND description IS NULL")
			.query(Integer.class).single()).isEqualTo(1);
	}

	@Test
	void theSameIdentitiesResultWhicheverSourceIsSyncedFirst() throws Exception {
		run("openrouter", "models");
		run("huggingface", "models");
		TreeSet<String> orFirst = grouping();
		TreeSet<String> orFirstCandidates = candidatePairs();
		TreeSet<String> orFirstSlugs = new TreeSet<>(jdbc.sql("SELECT slug FROM models WHERE slug NOT LIKE 'conflict/%'").query(String.class).list());

		reset();
		run("huggingface", "models");
		run("openrouter", "models");

		assertThat(grouping()).isEqualTo(orFirst);
		assertThat(candidatePairs()).isEqualTo(orFirstCandidates);
		assertThat(new TreeSet<>(jdbc.sql("SELECT slug FROM models WHERE slug NOT LIKE 'conflict/%'").query(String.class).list()))
			.isEqualTo(orFirstSlugs);
	}

	@Test
	void rerunningBothSourcesChangesNothing() throws Exception {
		run("openrouter", "models");
		run("huggingface", "models");
		Map<String, Object> before = jdbc.sql("""
				SELECT (SELECT count(*) FROM models) m, (SELECT count(*) FROM model_variants) v, (SELECT count(*) FROM external_ids) x,
				       (SELECT count(*) FROM model_lineage) l, (SELECT count(*) FROM identity_match_candidates) c,
				       (SELECT count(*) FROM field_claims) f""").query().singleRow();

		SyncRun or = run("openrouter", "models");
		SyncRun hf = run("huggingface", "models");

		assertThat(jdbc.sql("""
				SELECT (SELECT count(*) FROM models) m, (SELECT count(*) FROM model_variants) v, (SELECT count(*) FROM external_ids) x,
				       (SELECT count(*) FROM model_lineage) l, (SELECT count(*) FROM identity_match_candidates) c,
				       (SELECT count(*) FROM field_claims) f""").query().singleRow()).isEqualTo(before);
		assertThat(or.insertedCount() + or.updatedCount()).isZero();
		assertThat(hf.insertedCount() + hf.updatedCount()).isZero();
	}

	@Test
	void ownerConfirmedMergeMovesEverythingAndKeepsARedirect() throws Exception {
		run("openrouter", "models");
		run("huggingface", "models");
		UUID candidate = jdbc.sql("SELECT id FROM identity_match_candidates WHERE reason = 'similar_name_same_creator'")
			.query(UUID.class).single();
		UUID orModel = modelOfSlug("mistralai/mistral-7b-instruct");
		UUID hfModel = modelOfSlug("mistralai/mistral-7b-instruct-v0.3");

		ModelMergeService.MergeResult result = merges.confirm(candidate, "owner", "same model");

		assertThat(result.survivorId()).isEqualTo(orModel);   // the OpenRouter-known model survives
		assertThat(jdbc.sql("SELECT merged_into_model_id FROM models WHERE id = ?").param(hfModel).query(UUID.class).single())
			.isEqualTo(orModel);
		assertThat(grouping()).contains(
				"huggingface:hf_repo_id:mistralai/mistral-7b-instruct-v0.3 + openrouter:openrouter_model_id:mistralai/mistral-7b-instruct");
		assertThat(jdbc.sql("SELECT status FROM identity_match_candidates WHERE id = ?").param(candidate).query(String.class).single())
			.isEqualTo("confirmed");
		assertThat(jdbc.sql("SELECT count(*) FROM model_merge_log").query(Integer.class).single()).isEqualTo(1);
		assertThat(jdbc.sql("SELECT count(*) FROM field_claims WHERE model_id = ?").param(hfModel).query(Integer.class).single()).isZero();

		// A later Hugging Face sync keeps the repo with the survivor: no new duplicate.
		SyncRun hf = run("huggingface", "models");
		assertThat(hf.insertedCount()).isZero();
		assertThat(jdbc.sql("SELECT count(*) FROM models WHERE merged_into_model_id IS NULL AND slug LIKE 'mistralai/%'")
			.query(Integer.class).single()).isEqualTo(1);
		assertThatThrownBy(() -> merges.confirm(candidate, "owner", "again"))
			.isInstanceOf(ModelMergeService.CandidateNotPendingException.class);
	}

	@Test
	void rejectedSuggestionIsNeverRaisedAgain() throws Exception {
		run("openrouter", "models");
		run("huggingface", "models");
		UUID candidate = jdbc.sql("SELECT id FROM identity_match_candidates WHERE reason = 'similar_name_same_creator'")
			.query(UUID.class).single();

		merges.reject(candidate, "owner", "different models");
		run("openrouter", "models");
		run("huggingface", "models");

		List<String> statuses = jdbc.sql("SELECT status FROM identity_match_candidates WHERE reason = 'similar_name_same_creator'")
			.query(String.class).list();
		assertThat(statuses).containsExactly("rejected");
	}
}
