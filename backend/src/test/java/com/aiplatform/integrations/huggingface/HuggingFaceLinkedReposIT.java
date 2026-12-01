package com.aiplatform.integrations.huggingface;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.UUID;

import com.aiplatform.identity.IdentityResolutionIT;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** "linked-repos": repos named by OpenRouter whose author is NOT on the allow-list. Fake servers only. */
@IntegrationTest
class HuggingFaceLinkedReposIT {

	static final WireMockServer FAKE = new WireMockServer(options().dynamicPort().bindAddress("127.0.0.1"));
	static {
		FAKE.start();
	}

	@DynamicPropertySource
	static void props(DynamicPropertyRegistry r) {
		r.add("app.sources.openrouter.base-url", () -> FAKE.baseUrl() + "/or/api/v1");
		r.add("app.sources.huggingface.base-url", () -> FAKE.baseUrl() + "/hf/api");
		r.add("app.sources.huggingface.organizations", () -> "Qwen");                 // LiquidAI is NOT on the list
		r.add("app.sources.huggingface.import-approved", () -> "true");
		r.add("app.http.initial-backoff", () -> "10ms");
	}

	@AfterAll
	static void stop() {
		FAKE.stop();
	}

	static final String OR_MODELS = "{\"data\":[" + String.join(",",
			IdentityResolutionIT.orModel("liquid/lfm-3-1.7b", "LiquidAI: LFM3-1.7B", "LiquidAI/LFM3-1.7B"),
			IdentityResolutionIT.orModel("gone/old-model", "Gone: Old", "gone/deleted-repo"),
			IdentityResolutionIT.orModel("someone/quant", "Someone: Quant", "someone/quant-GGUF"),
			IdentityResolutionIT.orModel("cohere/command-x", "Cohere: Command X", "CohereForAI/command-x"))   // renamed upstream
			+ "],\"links\":{\"next\":null}}";

	@Autowired
	SyncOrchestrator orchestrator;

	@Autowired
	SyncRunRepository runs;

	@Autowired
	JdbcClient jdbc;

	@Autowired
	JsonMapper mapper;

	@BeforeEach
	void reset() throws Exception {
		jdbc.sql("""
				TRUNCATE sync_run_items, sync_runs, endpoint_prices, field_claims, model_merge_log, identity_match_candidates,
				         external_ids, source_records, endpoints, model_lineage, model_modalities, model_variants, models,
				         providers, organizations CASCADE""").update();
		FAKE.resetAll();
		FAKE.stubFor(get(urlEqualTo("/or/api/v1/models?output_modalities=all")).willReturn(IdentityResolutionIT.json(OR_MODELS)));
		FAKE.stubFor(get(urlPathEqualTo("/hf/api/models")).willReturn(IdentityResolutionIT.json("[]")));
		FAKE.stubFor(get(urlEqualTo("/hf/api/models/LiquidAI/LFM3-1.7B"))
			.willReturn(IdentityResolutionIT.json(IdentityResolutionIT.hfRepo("LiquidAI/LFM3-1.7B", ""))));
		FAKE.stubFor(get(urlEqualTo("/hf/api/models/gone/deleted-repo")).willReturn(aResponse().withStatus(404)));
		FAKE.stubFor(get(urlEqualTo("/hf/api/models/someone/quant-GGUF")).willReturn(IdentityResolutionIT.json(
				IdentityResolutionIT.hfRepo("someone/quant-GGUF", "\"gguf\",\"base_model:quantized:someone/quant\""))));
		// Hugging Face redirects the old name and answers with the NEW repo id.
		FAKE.stubFor(get(urlEqualTo("/hf/api/models/CohereForAI/command-x"))
			.willReturn(IdentityResolutionIT.json(IdentityResolutionIT.hfRepo("CohereLabs/command-x", ""))));
		run("openrouter", "models", false);
	}

	SyncRun run(String source, String job, boolean dryRun) throws InterruptedException {
		UUID id = orchestrator.start(source, job, dryRun, false);
		long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
		while (System.nanoTime() < deadline) {
			SyncRun r = runs.findById(id).orElseThrow();
			if (r.status().isFinished()) {
				return r;
			}
			Thread.sleep(25);
		}
		throw new AssertionError("run did not finish");
	}

	int hfVariants() {
		return jdbc.sql("SELECT count(*) FROM model_variants WHERE variant_key LIKE 'huggingface:%'").query(Integer.class).single();
	}

	@Test
	void dryRunReportsEverythingTheOwnerMustReviewAndWritesNothing() throws Exception {
		SyncRun dry = run("huggingface", "linked-repos", true);

		assertThat(dry.status()).isEqualTo(SyncStatus.SUCCEEDED);
		JsonNode r = mapper.readTree(dry.dryRunReport());
		assertThat(r.path("named_by_openrouter").asInt()).isEqualTo(4);
		assertThat(r.path("to_fetch").asInt()).isEqualTo(4);
		assertThat(r.path("licenses").path("apache-2.0").asInt()).isEqualTo(2);
		// Both resolve through OpenRouter's explicit reference, including the renamed repo (no "new_model").
		assertThat(r.path("identity_preview").path("explicit_reference").asInt()).isEqualTo(2);
		assertThat(r.path("identity_preview").has("new_model")).isFalse();
		assertThat(r.path("renamed_repos").get(0).asString()).isEqualTo("CohereForAI/command-x -> CohereLabs/command-x");
		assertThat(r.path("not_found").get(0).asString()).isEqualTo("gone/deleted-repo");
		assertThat(r.path("excluded_derivatives").get(0).asString()).isEqualTo("someone/quant-GGUF");
		assertThat(r.path("organization_name_pairs").toString()).contains("\"openrouter_organization\":\"liquid\"")
			.contains("\"huggingface_author\":\"LiquidAI\"");
		assertThat(hfVariants()).isZero();
		assertThat(jdbc.sql("SELECT count(*) FROM source_records WHERE record_type = 'hf_model'").query(Integer.class).single()).isZero();
	}

	@Test
	void approvedRunAttachesTheRepoToTheModelThatNamesItAndThenRestsFor24Hours() throws Exception {
		SyncRun real = run("huggingface", "linked-repos", false);

		assertThat(real.status()).isEqualTo(SyncStatus.SUCCEEDED);   // 404 and excluded are skipped, not failures
		assertThat(hfVariants()).isEqualTo(2);
		// Renamed repo: attached to the OpenRouter model that names its OLD id; both names point to one variant.
		assertThat(jdbc.sql("""
				SELECT m.slug FROM model_variants v JOIN models m ON m.id = v.model_id WHERE v.variant_key = 'huggingface:coherelabs/command-x'""")
			.query(String.class).single()).isEqualTo("cohere/command-x");
		assertThat(jdbc.sql("""
				SELECT count(DISTINCT model_variant_id) FROM external_ids
				WHERE id_type = 'hf_repo_id' AND external_id_normalized IN ('coherelabs/command-x', 'cohereforai/command-x')""")
			.query(Integer.class).single()).isEqualTo(1);
		assertThat(jdbc.sql("""
				SELECT m.slug FROM model_variants v JOIN models m ON m.id = v.model_id WHERE v.variant_key = 'huggingface:liquidai/lfm3-1.7b'""")
			.query(String.class).single()).isEqualTo("liquid/lfm-3-1.7b");
		int requests = FAKE.findAll(getRequestedFor(urlPathMatching("/hf/api/models/.+"))).size();

		SyncRun again = run("huggingface", "linked-repos", false);

		assertThat(again.status()).isEqualTo(SyncStatus.SUCCEEDED);
		// Only the two repos that were never stored (404, excluded) are asked again; the stored one is fresh.
		// Not asked again: the stored repo under its current name. Asked again: 404, excluded, and the renamed repo
		// (it is stored under its NEW name, so the old name OpenRouter uses is not "fresh").
		assertThat(FAKE.findAll(getRequestedFor(urlPathMatching("/hf/api/models/.+"))).size()).isEqualTo(requests + 3);
		assertThat(hfVariants()).isEqualTo(2);
	}
}
