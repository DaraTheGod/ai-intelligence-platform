package com.aiplatform.catalogue.api;

import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.util.UUID;

import com.aiplatform.integrations.openrouter.OpenRouterCatalogueSyncIT;
import com.aiplatform.sources.SyncOrchestrator;
import com.aiplatform.sources.SyncRunRepository;
import com.aiplatform.support.IntegrationTest;
import com.github.tomakehurst.wiremock.WireMockServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** Read API (slice 9) on a catalogue filled by the real jobs from the fake OpenRouter fixtures. */
@IntegrationTest
class CatalogueApiIT {

	static final WireMockServer FAKE = new WireMockServer(options().dynamicPort().bindAddress("127.0.0.1"));
	static {
		FAKE.start();
	}

	@DynamicPropertySource
	static void props(DynamicPropertyRegistry r) {
		r.add("app.sources.openrouter.base-url", () -> FAKE.baseUrl() + "/api/v1");
		r.add("app.sources.openrouter.endpoints-request-interval", () -> "0ms");
	}

	@AfterAll
	static void stop() {
		FAKE.stop();
	}

	@Autowired
	MockMvc mvc;

	@Autowired
	SyncOrchestrator orchestrator;

	@Autowired
	SyncRunRepository runs;

	@Autowired
	JdbcClient jdbc;

	@BeforeEach
	void fill() throws Exception {
		jdbc.sql("""
				TRUNCATE sync_run_items, sync_runs, endpoint_prices, field_claims, model_merge_log, identity_match_candidates,
				         external_ids, source_records, endpoints, model_lineage, model_modalities, model_variants, models,
				         providers, organizations CASCADE""").update();
		FAKE.resetAll();
		FAKE.stubFor(com.github.tomakehurst.wiremock.client.WireMock.get(urlEqualTo("/api/v1/models?output_modalities=all"))
			.willReturn(OpenRouterCatalogueSyncIT.json(OpenRouterCatalogueSyncIT.fixture("models_small.json"))));
		FAKE.stubFor(com.github.tomakehurst.wiremock.client.WireMock.get(urlEqualTo("/api/v1/providers"))
			.willReturn(OpenRouterCatalogueSyncIT.json(OpenRouterCatalogueSyncIT.fixture("providers_small.json"))));
		FAKE.stubFor(com.github.tomakehurst.wiremock.client.WireMock.get(urlPathMatching("/api/v1/models/.+/endpoints")).atPriority(10)
			.willReturn(OpenRouterCatalogueSyncIT.json("{\"data\":{\"endpoints\":[]}}")));
		FAKE.stubFor(com.github.tomakehurst.wiremock.client.WireMock.get(urlEqualTo("/api/v1/models/liquid/lfm-3-1.7b-20261106/endpoints")).atPriority(1)
			.willReturn(OpenRouterCatalogueSyncIT.json(OpenRouterCatalogueSyncIT.fixture("endpoints_lfm.json"))));
		for (String job : new String[] { "providers", "models", "endpoints" }) {
			UUID id = orchestrator.start("openrouter", job, false, false);
			long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
			while (!runs.findById(id).orElseThrow().status().isFinished() && System.nanoTime() < deadline) {
				Thread.sleep(25);
			}
		}
	}

	UUID modelId(String slug) {
		return jdbc.sql("SELECT id FROM models WHERE slug = ?").param(slug).query(UUID.class).single();
	}

	@Test
	void modelListIsPagedRoutersExcludedAndSourcesShown() throws Exception {
		mvc.perform(get("/api/v1/models").param("size", "2"))
			.andExpect(status().isOk())
			.andExpect(header().exists("X-Request-Id"))
			.andExpect(jsonPath("$.totalItems").value(6))          // 8 models minus 2 routers
			.andExpect(jsonPath("$.items.length()").value(2))
			.andExpect(jsonPath("$.totalPages").value(3))
			.andExpect(jsonPath("$.items[0].sources[0]").value("openrouter"));
		mvc.perform(get("/api/v1/models").param("kind", "router")).andExpect(jsonPath("$.totalItems").value(2));
	}

	@Test
	void filtersAndSearchWork() throws Exception {
		mvc.perform(get("/api/v1/models").param("outputModality", "embeddings"))
			.andExpect(jsonPath("$.totalItems").value(1))
			.andExpect(jsonPath("$.items[0].slug").value("perplexity/pplx-embed-v2-context-0.6b"));
		mvc.perform(get("/api/v1/models").param("q", "LFM")).andExpect(jsonPath("$.items[*].slug", hasItem("liquid/lfm-3-1.7b")));
		mvc.perform(get("/api/v1/models").param("hasEndpoints", "true"))
			.andExpect(jsonPath("$.items[*].slug", hasItem("liquid/lfm-3-1.7b")))
			.andExpect(jsonPath("$.totalItems").value(1));
		mvc.perform(get("/api/v1/models").param("minContext", "1000000"))
			.andExpect(jsonPath("$.items[*].slug", not(hasItem("liquid/lfm-3-1.7b"))));
	}

	@Test
	void invalidParametersGiveAClear400WithRequestId() throws Exception {
		mvc.perform(get("/api/v1/models").param("size", "500"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
			.andExpect(jsonPath("$.requestId").value(notNullValue()));
		mvc.perform(get("/api/v1/models").param("sort", "price")).andExpect(status().isBadRequest());
		mvc.perform(get("/api/v1/models").param("outputModality", "smell")).andExpect(status().isBadRequest());
		mvc.perform(get("/api/v1/models/not-a-uuid")).andExpect(status().isBadRequest());
	}

	@Test
	void modelDetailShowsIdentifiersAndAttribution() throws Exception {
		mvc.perform(get("/api/v1/models/" + modelId("liquid/lfm-3-1.7b")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.model.displayName").value("LiquidAI: LFM3-1.7B"))
			.andExpect(jsonPath("$.externalIds[*].externalId", hasItem("liquid/lfm-3-1.7b:free")))
			.andExpect(jsonPath("$.attribution[0].source").value("openrouter"))
			.andExpect(jsonPath("$.attribution[0].lastRetrievedAt").value(notNullValue()))
			.andExpect(jsonPath("$.releaseDate").doesNotExist());
	}

	@Test
	void endpointsShowExactPricesAsTextIncludingTimeTiers() throws Exception {
		mvc.perform(get("/api/v1/models/" + modelId("liquid/lfm-3-1.7b") + "/endpoints"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$[?(@.externalTag == 'reka/bf16')].currentPrices[?(@.componentRaw == 'prompt')].amount",
					hasItem("0.00000006")))   // exact text, never a rounded float
			.andExpect(jsonPath("$[?(@.externalTag == 'reka/bf16')].currentPrices[*].tierConditions.utc_start", hasItem(1400)))
			.andExpect(jsonPath("$[?(@.externalTag == 'unknown-host/fp8')].currentPrices[?(@.componentRaw == 'prompt')].variable", hasItem(true)));
		UUID endpoint = jdbc.sql("SELECT id FROM endpoints WHERE external_tag = 'reka/bf16'").query(UUID.class).single();
		mvc.perform(get("/api/v1/endpoints/" + endpoint + "/price-history")).andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(org.hamcrest.Matchers.greaterThan(3)));
	}

	@Test
	void provenanceListsEveryClaimWithItsSourceAndPath() throws Exception {
		mvc.perform(get("/api/v1/models/" + modelId("liquid/lfm-3-1.7b") + "/provenance"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.current[?(@.field == 'hugging_face_id')].value", hasItem("LiquidAI/LFM3-1.7B")))
			.andExpect(jsonPath("$.current[?(@.field == 'hugging_face_id')].sourcePath", hasItem("$.hugging_face_id")))
			.andExpect(jsonPath("$.current[*].source", hasItem("openrouter")));
	}

	@Test
	void mergedModelRedirectsToItsSurvivorAndUnknownIdsAre404() throws Exception {
		UUID survivor = modelId("liquid/lfm-3-1.7b");
		UUID merged = modelId("liquid/d1.3-ultra");
		jdbc.sql("UPDATE models SET merged_into_model_id = ? WHERE id = ?").params(survivor, merged).update();
		mvc.perform(get("/api/v1/models/" + merged + "/endpoints"))
			.andExpect(status().isPermanentRedirect())
			.andExpect(header().string("Location", "/api/v1/models/" + survivor + "/endpoints"));
		mvc.perform(get("/api/v1/models/" + UUID.randomUUID()))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"));
	}

	@Test
	void providersOrganizationsAndSources() throws Exception {
		mvc.perform(get("/api/v1/providers")).andExpect(jsonPath("$.totalItems").value(5));
		UUID reka = jdbc.sql("SELECT id FROM providers WHERE slug = 'reka'").query(UUID.class).single();
		mvc.perform(get("/api/v1/providers/" + reka + "/endpoints")).andExpect(jsonPath("$.totalItems").value(1));
		mvc.perform(get("/api/v1/organizations").param("q", "liquid")).andExpect(jsonPath("$.items[0].slug").value("liquid"));
		mvc.perform(get("/api/v1/sources"))
			.andExpect(jsonPath("$.length()").value(3))
			.andExpect(jsonPath("$[?(@.key == 'artificial_analysis')].syncEnabled", hasItem(false)))
			.andExpect(jsonPath("$[?(@.key == 'openrouter')].lastSuccessfulSync", hasItem(notNullValue())));
		assertThat(reka).isNotNull();
	}

	@Test
	void writeMethodsOnPublicRoutesAreRejected() throws Exception {
		mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/models"))
			.andExpect(status().is4xxClientError());
	}
}
