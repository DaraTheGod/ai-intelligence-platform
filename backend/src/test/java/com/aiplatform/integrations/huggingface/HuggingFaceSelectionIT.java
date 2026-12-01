package com.aiplatform.integrations.huggingface;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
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

/**
 * The D-2 selection (DECISIONS #48) and gaps G1–G4 + creator discovery (#56, #57), end to end against fake servers.
 * Seeds: Qwen, SeaLLMs. Threshold 5,000. SeaLLMs always included.
 */
@IntegrationTest
class HuggingFaceSelectionIT {

	static final WireMockServer FAKE = new WireMockServer(options().dynamicPort().bindAddress("127.0.0.1"));
	static {
		FAKE.start();
	}

	@DynamicPropertySource
	static void props(DynamicPropertyRegistry r) {
		r.add("app.sources.openrouter.base-url", () -> FAKE.baseUrl() + "/or/api/v1");
		r.add("app.sources.huggingface.base-url", () -> FAKE.baseUrl() + "/hf/api");
		r.add("app.sources.huggingface.organizations", () -> "Qwen,SeaLLMs");
		r.add("app.sources.huggingface.pipeline-tags", () -> "text-generation");
		r.add("app.sources.huggingface.min-downloads", () -> "5000");
		r.add("app.sources.huggingface.always-include-organizations", () -> "SeaLLMs");
		r.add("app.sources.huggingface.discover-linked-creators", () -> "true");
		r.add("app.sources.huggingface.import-approved", () -> "true");
		r.add("app.http.initial-backoff", () -> "10ms");
	}

	@AfterAll
	static void stop() {
		FAKE.stop();
	}

	static final String OR_MODELS = "{\"data\":[" + String.join(",",
			IdentityResolutionIT.orModel("liquid/lfm-3-1.7b", "LiquidAI: LFM3-1.7B", "LiquidAI/LFM3-1.7B"),   // creator not a seed
			IdentityResolutionIT.orModel("cohere/command-x", "Cohere: Command X", "CohereForAI/command-x"),   // renamed org
			IdentityResolutionIT.orModel("qwen/old-name", "Qwen: Old Name", "Qwen/Old-Name"),                // renamed repo (G3)
			IdentityResolutionIT.orModel("qwen/qwen3-vl", "Qwen: Qwen3 VL", "Qwen/Qwen3-VL"),                // other pipeline tag (G2)
			IdentityResolutionIT.orModel("someone/quant", "Someone: Quant", "someone/quant-GGUF"),           // quantized (G4)
			IdentityResolutionIT.orModel("gone/old", "Gone: Old", "gone/deleted-repo"),                      // 404
			IdentityResolutionIT.orModel("locked/x", "Locked: X", "locked/private-repo"))                    // 401
			+ "],\"links\":{\"next\":null}}";

	static String repo(String id, long downloads, String tags) {
		return IdentityResolutionIT.hfRepo(id, tags).replaceFirst("\\{", "{\"downloads\":" + downloads + ",");
	}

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
		FAKE.stubFor(get(urlPathEqualTo("/hf/api/models")).atPriority(10).willReturn(IdentityResolutionIT.json("[]")));
		listing("Qwen", repo("Qwen/Popular", 9000, ""), repo("Qwen/Rare", 10, ""), repo("Qwen/New-Name", 100, ""),
				repo("Qwen/Some-GGUF", 1_000_000, "\"gguf\""));
		listing("SeaLLMs", repo("SeaLLMs/Small", 3, ""));
		listing("LiquidAI", repo("LiquidAI/LFM3-1.7B", 50, ""), repo("LiquidAI/Other", 20000, ""));
		listing("CohereLabs", repo("CohereLabs/command-x", 10, ""));
		// Single-repo requests. Renamed repos answer with their NEW id (Hugging Face redirects).
		single("LiquidAI/LFM3-1.7B", repo("LiquidAI/LFM3-1.7B", 50, ""));
		single("CohereForAI/command-x", repo("CohereLabs/command-x", 10, ""));
		single("Qwen/Old-Name", repo("Qwen/New-Name", 100, ""));
		single("Qwen/Qwen3-VL", repo("Qwen/Qwen3-VL", 1, "").replace("text-generation", "image-text-to-text"));
		single("someone/quant-GGUF", repo("someone/quant-GGUF", 7, "\"gguf\",\"base_model:quantized:someone/quant\"")
				.replace("\"safetensors\":{\"total\":1000000},", ""));   // GGUF files only
		FAKE.stubFor(get(urlPathEqualTo("/hf/api/models/gone/deleted-repo")).willReturn(aResponse().withStatus(404)));
		FAKE.stubFor(get(urlPathEqualTo("/hf/api/models/locked/private-repo")).willReturn(aResponse().withStatus(401)));
		run(false, "openrouter");
	}

	void listing(String author, String... repos) {
		FAKE.stubFor(get(urlPathEqualTo("/hf/api/models")).atPriority(1).withQueryParam("author", equalTo(author))
			.willReturn(IdentityResolutionIT.json("[" + String.join(",", repos) + "]")));
	}

	void single(String asRequested, String body) {
		FAKE.stubFor(get(urlPathEqualTo("/hf/api/models/" + asRequested)).willReturn(IdentityResolutionIT.json(body)));
	}

	SyncRun run(boolean dryRun, String source) throws InterruptedException {
		UUID id = orchestrator.start(source, "models", dryRun, false);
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

	List<String> hfVariants() {
		return jdbc.sql("SELECT variant_key FROM model_variants WHERE variant_key LIKE 'huggingface:%' ORDER BY 1")
			.query(String.class).list();
	}

	String modelOfVariant(String key) {
		return jdbc.sql("SELECT m.slug FROM model_variants v JOIN models m ON m.id = v.model_id WHERE v.variant_key = ?")
			.param(key).query(String.class).single();
	}

	static List<String> strings(JsonNode arr) {
		List<String> out = new ArrayList<>();
		arr.values().forEach(v -> out.add(v.asString()));
		return out;
	}

	static final List<String> EXPECTED = List.of("huggingface:coherelabs/command-x", "huggingface:liquidai/lfm3-1.7b",
			"huggingface:liquidai/other", "huggingface:qwen/new-name", "huggingface:qwen/popular", "huggingface:qwen/qwen3-vl",
			"huggingface:seallms/small", "huggingface:someone/quant-gguf");

	@Test
	void dryRunAppliesTheSelectionRuleAndWritesNothing() throws Exception {
		SyncRun dry = run(true, "huggingface");

		assertThat(dry.status()).isEqualTo(SyncStatus.SUCCEEDED);
		JsonNode r = mapper.readTree(dry.dryRunReport());
		assertThat(r.path("named_by_openrouter").asInt()).isEqualTo(7);
		// Discovery: creators of OpenRouter-linked repos are listed too, found automatically (#56).
		assertThat(strings(r.path("discovered_organizations"))).containsExactly("CohereLabs", "LiquidAI", "someone");
		assertThat(strings(r.path("renamed_repos"))).containsExactlyInAnyOrder(
				"CohereForAI/command-x -> CohereLabs/command-x", "Qwen/Old-Name -> Qwen/New-Name");
		assertThat(strings(r.path("not_found"))).containsExactly("gone/deleted-repo");
		assertThat(strings(r.path("not_accessible"))).containsExactly("locked/private-repo");

		assertThat(r.path("selected").asInt()).isEqualTo(8);
		assertThat(r.path("not_selected").asInt()).isEqualTo(1);          // Qwen/Rare: 10 downloads, not linked
		assertThat(r.path("excluded_derivatives").asInt()).isEqualTo(1);  // Qwen/Some-GGUF: not linked
		assertThat(r.path("selected_by_reason").path("openrouter_linked").asInt()).isEqualTo(5);
		assertThat(r.path("selected_by_reason").path("downloads_threshold").asInt()).isEqualTo(2);  // Qwen/Popular, LiquidAI/Other
		assertThat(r.path("selected_by_reason").path("always_include_creator").asInt()).isEqualTo(1);
		assertThat(r.path("selected_quantized_weights").asInt()).isEqualTo(1);
		assertThat(r.path("organizations").path("Qwen").path("listed").asInt()).isEqualTo(4);
		assertThat(r.path("organizations").path("Qwen").path("selected").asInt()).isEqualTo(3);

		// Identity: every linked repo joins its OpenRouter model (renames included); no false conflicts (G3).
		assertThat(r.path("identity_preview").path("explicit_reference").asInt()).isEqualTo(5);
		assertThat(r.path("identity_preview").path("new_model").asInt()).isEqualTo(3);
		assertThat(r.path("conflicts_for_review")).isEmpty();
		assertThat(r.path("organization_name_pairs").toString()).contains("\"huggingface_author\":\"LiquidAI\"");
		List<String> rows = new ArrayList<>();
		r.path("selected_repos").values().forEach(v -> rows.add("huggingface:" + v.path("repo").asString().toLowerCase()));
		assertThat(rows).containsExactlyElementsOf(EXPECTED);

		assertThat(hfVariants()).isEmpty();
		assertThat(jdbc.sql("SELECT count(*) FROM source_records WHERE record_type = 'hf_model'").query(Integer.class).single()).isZero();
	}

	@Test
	void importStoresExactlyTheSelectionAndARerunChangesNothing() throws Exception {
		SyncRun real = run(false, "huggingface");

		assertThat(real.status()).as(real.errorSummary()).isEqualTo(SyncStatus.SUCCEEDED);   // 404/401 skipped, not failures
		assertThat(hfVariants()).containsExactlyElementsOf(EXPECTED);
		// Renamed repos join the OpenRouter model that names the OLD id; both names point to one variant (G3).
		assertThat(modelOfVariant("huggingface:coherelabs/command-x")).isEqualTo("cohere/command-x");
		assertThat(modelOfVariant("huggingface:qwen/new-name")).isEqualTo("qwen/old-name");
		assertThat(jdbc.sql("""
				SELECT count(DISTINCT model_variant_id) FROM external_ids
				WHERE id_type = 'hf_repo_id' AND external_id_normalized IN ('qwen/new-name', 'qwen/old-name')""")
			.query(Integer.class).single()).isEqualTo(1);
		// G2: a seed creator's repo with another pipeline tag is still found, through OpenRouter's reference.
		assertThat(modelOfVariant("huggingface:qwen/qwen3-vl")).isEqualTo("qwen/qwen3-vl");
		// G4: OpenRouter-linked quantized repo stored, marked as quantized weights.
		assertThat(jdbc.sql("SELECT variant_type || '/' || format FROM model_variants WHERE variant_key = 'huggingface:someone/quant-gguf'")
			.query(String.class).single()).isEqualTo("weights_quantized/gguf");
		assertThat(modelOfVariant("huggingface:someone/quant-gguf")).isEqualTo("someone/quant");
		assertThat(jdbc.sql("SELECT count(*) FROM models WHERE slug LIKE 'cohere%' OR slug LIKE '%~hf'").query(Integer.class).single())
			.isEqualTo(1);   // no duplicate next to cohere/command-x
		// Downloads are used to select, never stored.
		assertThat(jdbc.sql("SELECT count(*) FROM source_records WHERE jsonb_exists(raw_payload, 'downloads')").query(Integer.class).single()).isZero();

		SyncRun again = run(false, "huggingface");

		assertThat(again.status()).isEqualTo(SyncStatus.SUCCEEDED);
		assertThat(again.insertedCount() + again.updatedCount()).isZero();
		assertThat(hfVariants()).containsExactlyElementsOf(EXPECTED);
	}

	@Test
	void anImportedRepoStaysTrackedWhenItsDownloadsDrop() throws Exception {
		run(false, "huggingface");
		listing("Qwen", repo("Qwen/Popular", 12, ""), repo("Qwen/Rare", 10, ""), repo("Qwen/New-Name", 100, ""),
				repo("Qwen/Some-GGUF", 1_000_000, "\"gguf\""));

		SyncRun again = run(false, "huggingface");

		assertThat(again.status()).isEqualTo(SyncStatus.SUCCEEDED);
		assertThat(hfVariants()).containsExactlyElementsOf(EXPECTED);
		assertThat(jdbc.sql("SELECT listing_status FROM model_variants WHERE variant_key = 'huggingface:qwen/popular'")
			.query(String.class).single()).isEqualTo("listed");
	}

	@Test
	void aRepoNamedBySeveralOpenRouterModelsIsKeptSeparateWithAClearMarker() throws Exception {
		String both = OR_MODELS.replace("]," + "\"links\"", "," + IdentityResolutionIT.orModel("liquid/lfm-3-1.7b-stt",
				"LiquidAI: LFM3-1.7B STT", "LiquidAI/LFM3-1.7B") + "],\"links\"");
		FAKE.stubFor(get(urlEqualTo("/or/api/v1/models?output_modalities=all")).willReturn(IdentityResolutionIT.json(both)));
		run(false, "openrouter");

		run(false, "huggingface");

		assertThat(modelOfVariant("huggingface:liquidai/lfm3-1.7b")).isEqualTo("liquidai/lfm3-1.7b~hf");
		assertThat(jdbc.sql("""
				SELECT count(*) FROM identity_match_candidates WHERE reason = 'conflicting_explicit_reference' AND status = 'pending'""")
			.query(Integer.class).single()).isEqualTo(2);   // one suggestion per OpenRouter model; the owner decides
	}
}
