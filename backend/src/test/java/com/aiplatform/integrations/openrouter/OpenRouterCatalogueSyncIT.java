package com.aiplatform.integrations.openrouter;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * OpenRouter providers + models jobs end to end against a FAKE OpenRouter (WireMock) serving trimmed real
 * samples (fixtures/openrouter). No real network call is made; the first real run is the slice 5 review stop.
 */
@IntegrationTest
public class OpenRouterCatalogueSyncIT {

	static final WireMockServer FAKE_OPENROUTER = new WireMockServer(options().dynamicPort().bindAddress("127.0.0.1"));
	static {
		FAKE_OPENROUTER.start();
	}

	@DynamicPropertySource
	static void pointAtFake(DynamicPropertyRegistry r) {
		r.add("app.sources.openrouter.base-url", () -> FAKE_OPENROUTER.baseUrl() + "/api/v1");
		r.add("app.http.initial-backoff", () -> "10ms");   // keep retry tests fast
	}

	@AfterAll
	static void stopFake() {
		FAKE_OPENROUTER.stop();
	}

	static final List<String> CATALOGUE_TABLES = List.of("organizations", "providers", "models", "model_variants",
			"model_modalities", "external_ids", "source_records", "field_claims");

	@Autowired
	SyncOrchestrator orchestrator;

	@Autowired
	SyncRunRepository runs;

	@Autowired
	JdbcClient jdbc;

	@Autowired
	JsonMapper mapper;

	ObjectNode models;

	@BeforeEach
	void reset() throws IOException {
		jdbc.sql("""
				TRUNCATE sync_run_items, sync_runs, endpoint_prices, field_claims, model_merge_log, identity_match_candidates,
				         external_ids, source_records, endpoints, model_lineage, model_modalities, model_variants, models,
				         providers, organizations CASCADE""").update();
		FAKE_OPENROUTER.resetAll();
		models = (ObjectNode) mapper.readTree(fixture("models_small.json"));
		serveModels(models);
		FAKE_OPENROUTER.stubFor(get(urlEqualTo("/api/v1/providers")).willReturn(json(fixture("providers_small.json"))));
	}

	// ------------------------------------------------------------------ helpers

	public static String fixture(String name) throws IOException {
		try (InputStream in = OpenRouterCatalogueSyncIT.class.getResourceAsStream("/fixtures/openrouter/" + name)) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	public static com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder json(String body) {
		return aResponse().withStatus(200).withHeader("Content-Type", "application/json").withBody(body);
	}

	void serveModels(JsonNode body) {
		FAKE_OPENROUTER.stubFor(get(urlEqualTo("/api/v1/models?output_modalities=all")).willReturn(json(body.toString())));
	}

	SyncRun run(String job, boolean dryRun) throws InterruptedException {
		UUID id = orchestrator.start("openrouter", job, dryRun, false);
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

	Map<String, Integer> rowCounts() {
		Map<String, Integer> counts = new LinkedHashMap<>();
		for (String t : CATALOGUE_TABLES) {
			counts.put(t, jdbc.sql("SELECT count(*) FROM " + t).query(Integer.class).single());
		}
		return counts;
	}

	String modelField(String slug, String column) {
		return jdbc.sql("SELECT " + column + "::text FROM models WHERE slug = ?").param(slug).query(String.class).single();
	}

	ArrayNode data() {
		return (ArrayNode) models.get("data");
	}

	// ------------------------------------------------------------------ tests

	@Test
	void firstSyncStoresTheCatalogueAndASecondSyncChangesNothing() throws Exception {
		SyncRun providers = run("providers", false);
		SyncRun first = run("models", false);

		assertThat(providers.status()).isEqualTo(SyncStatus.SUCCEEDED);
		assertThat(providers.insertedCount()).isEqualTo(5);
		assertThat(first.status()).isEqualTo(SyncStatus.SUCCEEDED);
		assertThat(first.processedItems()).isEqualTo(11);
		assertThat(first.skippedCount()).isEqualTo(1);            // alias whose target is not listed
		// 7 listed models + 1 model known only through its ":batch" offering
		assertThat(jdbc.sql("SELECT count(*) FROM models").query(Integer.class).single()).isEqualTo(8);
		Map<String, Integer> before = rowCounts();

		SyncRun secondProviders = run("providers", false);
		SyncRun second = run("models", false);

		assertThat(rowCounts()).isEqualTo(before);                  // zero new rows anywhere
		assertThat(secondProviders.unchangedCount()).isEqualTo(5);
		assertThat(second.insertedCount()).isZero();
		assertThat(second.updatedCount()).isZero();
		assertThat(second.unchangedCount()).isEqualTo(10);
		assertThat(second.status()).isEqualTo(SyncStatus.SUCCEEDED);
	}

	@Test
	void offeringsAliasesAndRoutersAreHandledWithoutInventingModels() throws Exception {
		run("models", false);

		// Model listed only as "openai/o4-mini:batch": created once, name without " (batch)".
		assertThat(modelField("openai/o4-mini", "display_name")).doesNotEndWith("(batch)");
		// ":free" offering points to the same model as the plain id.
		List<UUID> lfmTargets = jdbc.sql("""
				SELECT DISTINCT model_id FROM external_ids
				WHERE id_type = 'openrouter_model_id' AND external_id_normalized IN ('liquid/lfm-3-1.7b', 'liquid/lfm-3-1.7b:free')""")
			.query(UUID.class).list();
		assertThat(lfmTargets).hasSize(1);
		// Alias → its listed target; alias with an unlisted target creates nothing.
		UUID aliasTarget = jdbc.sql("SELECT model_id FROM external_ids WHERE id_type = 'openrouter_alias'").query(UUID.class).single();
		assertThat(aliasTarget).isEqualTo(jdbc.sql("SELECT id FROM models WHERE slug = 'google/gemini-4-hydrogen'").query(UUID.class).single());
		assertThat(jdbc.sql("SELECT count(*) FROM models WHERE slug LIKE '%latest%'").query(Integer.class).single()).isZero();
		// Routers
		assertThat(modelField("openrouter/auto", "model_kind")).isEqualTo("router");
		assertThat(modelField("nvidia/switchyard", "model_kind")).isEqualTo("router");
		assertThat(modelField("liquid/lfm-3-1.7b", "model_kind")).isEqualTo("model");
	}

	@Test
	void modalitiesUseTheControlledVocabularyAndKeepRawWords() throws Exception {
		run("models", false);
		List<String> decisions = jdbc.sql("""
				SELECT mm.direction || ':' || mm.modality || ':' || mm.raw_value FROM model_modalities mm
				JOIN models m ON m.id = mm.model_id WHERE m.slug = 'liquid/d1.3-ultra' ORDER BY 1""").query(String.class).list();
		assertThat(decisions).containsExactly("input:image:image", "input:text:text", "output:other:decisions");
		assertThat(jdbc.sql("""
				SELECT count(*) FROM model_modalities mm JOIN models m ON m.id = mm.model_id
				WHERE m.slug = 'perplexity/pplx-embed-v2-context-0.6b' AND mm.direction = 'output' AND mm.modality = 'embeddings'""")
			.query(Integer.class).single()).isEqualTo(1);
	}

	@Test
	void noArtificialAnalysisOrBenchmarkDataIsStoredAnywhere() throws Exception {
		assertThat(models.toString()).contains("artificial_analysis");   // the fixture DOES contain a (fake) value
		run("models", false);
		assertThat(jdbc.sql("SELECT count(*) FROM source_records WHERE raw_payload::text LIKE '%benchmarks%' OR raw_payload::text LIKE '%artificial_analysis%'")
			.query(Integer.class).single()).isZero();
		assertThat(jdbc.sql("SELECT count(*) FROM field_claims WHERE value::text LIKE '%artificial_analysis%' OR field_key LIKE '%benchmark%'")
			.query(Integer.class).single()).isZero();
	}

	@Test
	void emptyHuggingFaceIdIsUnknownAndARealOneIsAClaim() throws Exception {
		run("models", false);
		String sql = """
				SELECT value::text FROM field_claims c JOIN models m ON m.id = c.model_id
				WHERE m.slug = ? AND c.field_key = 'hugging_face_id' AND c.superseded_at IS NULL""";
		assertThat(jdbc.sql(sql).param("openai/o4-mini").query(String.class).list()).isEmpty();
		assertThat(jdbc.sql(sql).param("liquid/lfm-3-1.7b").query(String.class).single()).isEqualTo("\"LiquidAI/LFM3-1.7B\"");
	}

	@Test
	void aChangedFieldIsUpdatedAndItsHistoryKept() throws Exception {
		run("models", false);
		for (JsonNode m : data()) {
			if ("liquid/lfm-3-1.7b".equals(m.get("id").asString())) {
				((ObjectNode) m).put("description", "Changed description for the test");
			}
		}
		serveModels(models);

		SyncRun second = run("models", false);

		assertThat(second.updatedCount()).isEqualTo(1);
		assertThat(modelField("liquid/lfm-3-1.7b", "description")).isEqualTo("Changed description for the test");
		assertThat(jdbc.sql("""
				SELECT count(*) FROM field_claims c JOIN models m ON m.id = c.model_id
				WHERE m.slug = 'liquid/lfm-3-1.7b' AND c.field_key = 'description'""").query(Integer.class).single()).isEqualTo(2);
	}

	@Test
	void aModelThatDisappearsIsMarkedNotSeenButNotDeleted() throws Exception {
		run("models", false);
		ArrayNode kept = mapper.createArrayNode();
		data().forEach(m -> {
			if (!"microsoft/mai-image-2.7-flash".equals(m.get("id").asString())) {
				kept.add(m);
			}
		});
		models.set("data", kept);
		serveModels(models);

		run("models", false);

		assertThat(modelField("microsoft/mai-image-2.7-flash", "listing_status")).isEqualTo("not_seen");
		assertThat(modelField("liquid/lfm-3-1.7b", "listing_status")).isEqualTo("listed");
	}

	@Test
	void dryRunReportsCountsAndWritesNothing() throws Exception {
		SyncRun dry = run("models", true);

		assertThat(dry.status()).isEqualTo(SyncStatus.SUCCEEDED);
		assertThat(dry.dryRun()).isTrue();
		assertThat(rowCounts().values()).allMatch(n -> n == 0);
		JsonNode report = mapper.readTree(dry.dryRunReport());
		assertThat(report.path("models").path("inserted").asInt()).isEqualTo(7);
		assertThat(report.path("offerings").path("inserted").asInt()).isEqualTo(2);
		assertThat(report.path("aliases").path("inserted").asInt()).isEqualTo(2);
		assertThat(report.path("routers").asInt()).isEqualTo(2);
	}

	@Test
	void upstreamOutageFailsTheRunWithASafeSummary() throws Exception {
		FAKE_OPENROUTER.stubFor(get(urlEqualTo("/api/v1/models?output_modalities=all")).willReturn(aResponse().withStatus(503)));

		SyncRun failed = run("models", false);

		assertThat(failed.status()).isEqualTo(SyncStatus.FAILED);
		assertThat(failed.errorSummary()).startsWith("HTTP_SERVER_ERROR").contains("503");
		assertThat(rowCounts().get("models")).isZero();
	}

	@Test
	void paginationViaLinksNextIsFollowed() throws Exception {
		ArrayNode all = data();
		ObjectNode page1 = mapper.createObjectNode();
		ArrayNode first = page1.putArray("data");
		ObjectNode page2 = mapper.createObjectNode();
		ArrayNode second = page2.putArray("data");
		for (int i = 0; i < all.size(); i++) {
			(i < 5 ? first : second).add(all.get(i));
		}
		page1.putObject("links").put("next", "/models?output_modalities=all&offset=5");
		page2.putObject("links").putNull("next");
		serveModels(page1);
		FAKE_OPENROUTER.stubFor(get(urlEqualTo("/api/v1/models?output_modalities=all&offset=5")).willReturn(json(page2.toString())));

		SyncRun r = run("models", false);

		assertThat(r.processedItems()).isEqualTo(11);
		assertThat(jdbc.sql("SELECT count(*) FROM models").query(Integer.class).single()).isEqualTo(8);
	}
}
