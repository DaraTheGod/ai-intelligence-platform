package com.aiplatform.integrations.openrouter;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * OpenRouter endpoints + exact prices against a FAKE OpenRouter (WireMock). No real network call.
 * The lfm model's endpoint list is a real-shaped response with deliberate edge cases; every other
 * model gets a generic one-endpoint list.
 */
@IntegrationTest
class OpenRouterEndpointsSyncIT {

	static final WireMockServer FAKE = new WireMockServer(options().dynamicPort().bindAddress("127.0.0.1"));
	static {
		FAKE.start();
	}

	@DynamicPropertySource
	static void props(DynamicPropertyRegistry r) {
		r.add("app.sources.openrouter.base-url", () -> FAKE.baseUrl() + "/api/v1");
		r.add("app.sources.openrouter.endpoints-request-interval", () -> "0ms");
		r.add("app.http.initial-backoff", () -> "10ms");
	}

	@AfterAll
	static void stop() {
		FAKE.stop();
	}

	static final String LFM_DETAILS = "/api/v1/models/liquid/lfm-3-1.7b-20261106/endpoints";

	@Autowired
	SyncOrchestrator orchestrator;

	@Autowired
	SyncRunRepository runs;

	@Autowired
	JdbcClient jdbc;

	@Autowired
	JsonMapper mapper;

	ObjectNode lfmEndpoints;
	int distinctAddresses;

	@BeforeEach
	void setUp() throws Exception {
		jdbc.sql("""
				TRUNCATE sync_run_items, sync_runs, endpoint_prices, field_claims, model_merge_log, identity_match_candidates,
				         external_ids, source_records, endpoints, model_lineage, model_modalities, model_variants, models,
				         providers, organizations CASCADE""").update();
		FAKE.resetAll();
		String models = OpenRouterCatalogueSyncIT.fixture("models_small.json");
		FAKE.stubFor(get(urlEqualTo("/api/v1/models?output_modalities=all")).willReturn(OpenRouterCatalogueSyncIT.json(models)));
		FAKE.stubFor(get(urlEqualTo("/api/v1/providers"))
			.willReturn(OpenRouterCatalogueSyncIT.json(OpenRouterCatalogueSyncIT.fixture("providers_small.json"))));
		lfmEndpoints = (ObjectNode) mapper.readTree(OpenRouterCatalogueSyncIT.fixture("endpoints_lfm.json"));
		serveLfm();

		// Every other model: a one-endpoint list carrying THAT model's own id (as real responses do).
		String generic = OpenRouterCatalogueSyncIT.fixture("endpoints_generic.json");
		TreeSet<String> addresses = new TreeSet<>();
		for (JsonNode m : mapper.readTree(models).path("data").values()) {
			String id = m.path("id").asString();
			String details = m.path("links").path("details").asString();
			if (id.startsWith("~") || !addresses.add(details) || details.equals(LFM_DETAILS)) {
				continue;
			}
			ObjectNode body = (ObjectNode) mapper.readTree(generic);
			((ObjectNode) body.path("data")).put("id", id);
			((ObjectNode) body.path("data").path("endpoints").get(0)).put("model_id", id);
			FAKE.stubFor(get(urlEqualTo(details)).atPriority(5).willReturn(OpenRouterCatalogueSyncIT.json(body.toString())));
		}
		distinctAddresses = addresses.size();

		assertThat(run("providers", false, false).status()).isEqualTo(SyncStatus.SUCCEEDED);
		assertThat(run("models", false, false).status()).isEqualTo(SyncStatus.SUCCEEDED);
	}

	void serveLfm() {
		FAKE.stubFor(get(urlEqualTo(LFM_DETAILS)).atPriority(1).willReturn(OpenRouterCatalogueSyncIT.json(lfmEndpoints.toString())));
	}

	SyncRun run(String job, boolean dryRun, boolean force) throws InterruptedException {
		UUID id = orchestrator.start("openrouter", job, dryRun, force);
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

	int endpointRequests() {
		return FAKE.findAll(getRequestedFor(urlPathMatching("/api/v1/models/.+/endpoints"))).size();
	}

	List<String> itemCodes(UUID runId) {
		return runs.findItems(runId).stream().map(SyncRunRepository.SyncRunItem::errorCode).toList();
	}

	Map<String, Object> lfmPrice(String component, Long tier) {
		return jdbc.sql("""
				SELECT p.amount, p.raw_value, p.unit, p.is_variable FROM endpoint_prices p JOIN endpoints e ON e.id = p.endpoint_id
				WHERE e.external_tag = 'reka/bf16' AND p.component_raw = ? AND p.tier_min_prompt_tokens IS NOT DISTINCT FROM ?
				  AND p.tier_conditions IS NULL AND p.valid_to IS NULL""").params(component, tier).query().singleRow();
	}

	@Test
	void eachAddressIsFetchedOnceAndPricesAreStoredExactly() throws Exception {
		SyncRun r = run("endpoints", false, false);

		assertThat(r.status()).isEqualTo(SyncStatus.SUCCEEDED);
		assertThat(endpointRequests()).isEqualTo(distinctAddresses);                 // "x/y" and "x/y:free" share one address
		FAKE.verify(1, getRequestedFor(urlEqualTo(LFM_DETAILS)));
		FAKE.verify(0, getRequestedFor(urlPathMatching("/api/v1/models/~.*")));         // aliases are not fetched

		assertThat((BigDecimal) lfmPrice("prompt", null).get("amount")).isEqualByComparingTo("0.00000006");
		assertThat(lfmPrice("prompt", null).get("unit")).isEqualTo("per_token");
		assertThat((BigDecimal) lfmPrice("prompt", 272000L).get("amount")).isEqualByComparingTo("0.00000012");   // tier
		assertThat(lfmPrice("discount", null).get("unit")).isEqualTo("unknown");
		// Time-of-day tiers (P-14): stored with their exact, uninterpreted conditions.
		List<String> conditions = jdbc.sql("""
				SELECT p.tier_conditions::text || ' ' || p.raw_value FROM endpoint_prices p JOIN endpoints e ON e.id = p.endpoint_id
				WHERE e.external_tag = 'reka/bf16' AND p.component_raw = 'prompt' AND p.tier_conditions IS NOT NULL
				ORDER BY 1""").query(String.class).list();
		assertThat(conditions).containsExactly(
				"{\"utc_end\": 0, \"utc_start\": 1400} 0.00000003",
				"{\"utc_end\": 1400, \"utc_days\": [1, 2, 3], \"utc_start\": 0} 0.00000004");
		Map<String, Object> variable = jdbc.sql("""
				SELECT p.amount, p.is_variable, e.provider_id FROM endpoint_prices p JOIN endpoints e ON e.id = p.endpoint_id
				WHERE e.external_tag = 'unknown-host/fp8' AND p.component_raw = 'prompt'""").query().singleRow();
		assertThat(variable.get("is_variable")).isEqualTo(true);
		assertThat(variable.get("amount")).isNull();
		assertThat(variable.get("provider_id")).isNull();                               // unknown provider: not guessed
		assertThat(itemCodes(r.id())).contains("PROVIDER_NOT_MATCHED", "PRICE_NOT_STORED");
		assertThat(jdbc.sql("SELECT provider_id FROM endpoints WHERE external_tag = 'reka/bf16'").query(UUID.class).single())
			.isEqualTo(jdbc.sql("SELECT id FROM providers WHERE slug = 'reka'").query(UUID.class).single());
		assertThat(jdbc.sql("""
				SELECT count(*) FROM source_records WHERE record_type = 'openrouter_model_endpoints'
				AND (raw_payload::text LIKE '%uptime_%' OR raw_payload::text LIKE '%latency_%' OR raw_payload::text LIKE '%throughput_%')""")
			.query(Integer.class).single()).isZero();
	}

	@Test
	void secondRunWithinTheFreshnessPeriodMakesNoRequests() throws Exception {
		run("endpoints", false, false);
		int requests = endpointRequests();
		int prices = jdbc.sql("SELECT count(*) FROM endpoint_prices").query(Integer.class).single();

		SyncRun second = run("endpoints", false, false);

		assertThat(endpointRequests()).isEqualTo(requests);
		assertThat(second.unchangedCount()).isEqualTo(distinctAddresses);
		assertThat(jdbc.sql("SELECT count(*) FROM endpoint_prices").query(Integer.class).single()).isEqualTo(prices);
	}

	@Test
	void forcedRunRefetchesButIdenticalDataChangesNothing() throws Exception {
		run("endpoints", false, false);
		int prices = jdbc.sql("SELECT count(*) FROM endpoint_prices").query(Integer.class).single();
		int endpoints = jdbc.sql("SELECT count(*) FROM endpoints").query(Integer.class).single();

		SyncRun forced = run("endpoints", false, true);

		assertThat(endpointRequests()).isEqualTo(2 * distinctAddresses);
		assertThat(forced.unchangedCount()).isEqualTo(distinctAddresses);
		assertThat(forced.insertedCount() + forced.updatedCount()).isZero();
		assertThat(jdbc.sql("SELECT count(*) FROM endpoint_prices").query(Integer.class).single()).isEqualTo(prices);
		assertThat(jdbc.sql("SELECT count(*) FROM endpoints").query(Integer.class).single()).isEqualTo(endpoints);
	}

	@Test
	void aPriceChangeKeepsTheOldPriceAsHistory() throws Exception {
		run("endpoints", false, false);
		((ObjectNode) lfmEndpoints.path("data").path("endpoints").get(0).path("pricing")).put("prompt", "0.00000007");
		serveLfm();

		SyncRun r = run("endpoints", false, true);

		assertThat(r.updatedCount()).isEqualTo(1);
		List<Map<String, Object>> history = jdbc.sql("""
				SELECT p.raw_value, p.valid_to FROM endpoint_prices p JOIN endpoints e ON e.id = p.endpoint_id
				WHERE e.external_tag = 'reka/bf16' AND p.component_raw = 'prompt' AND p.tier_min_prompt_tokens IS NULL
				  AND p.tier_conditions IS NULL
				ORDER BY p.valid_from, p.raw_value""").query().listOfRows();
		assertThat(history).hasSize(2);
		assertThat(history).anySatisfy(h -> {
			assertThat(h.get("raw_value")).isEqualTo("0.00000006");
			assertThat(h.get("valid_to")).isNotNull();
		});
		assertThat(history).anySatisfy(h -> {
			assertThat(h.get("raw_value")).isEqualTo("0.00000007");
			assertThat(h.get("valid_to")).isNull();
		});
	}

	@Test
	void anEndpointThatDisappearsIsMarkedNotSeen() throws Exception {
		run("endpoints", false, false);
		var list = (tools.jackson.databind.node.ArrayNode) lfmEndpoints.path("data").path("endpoints");
		list.remove(1);   // "Unknown Host" endpoint gone
		serveLfm();

		run("endpoints", false, true);

		assertThat(jdbc.sql("SELECT listing_status FROM endpoints WHERE external_tag = 'unknown-host/fp8'").query(String.class).single())
			.isEqualTo("not_seen");
		assertThat(jdbc.sql("SELECT listing_status FROM endpoints WHERE external_tag = 'reka/bf16'").query(String.class).single())
			.isEqualTo("listed");
	}

	@Test
	void dryRunMakesNoEndpointRequestsAndReportsTheWork() throws Exception {
		SyncRun dry = run("endpoints", true, false);

		assertThat(endpointRequests()).isZero();
		assertThat(jdbc.sql("SELECT count(*) FROM endpoints").query(Integer.class).single()).isZero();
		JsonNode report = mapper.readTree(dry.dryRunReport());
		assertThat(report.path("addresses").asInt()).isEqualTo(distinctAddresses);
		assertThat(report.path("would_fetch").asInt()).isEqualTo(distinctAddresses);
	}

	@Test
	void anEndpointIsLinkedToTheModelItNamesWhicheverListItAppearsIn() throws Exception {
		// Every other model's list ALSO contains lfm's "reka/bf16" endpoint (stating model_id = liquid/lfm-3-1.7b).
		ObjectNode clash = (ObjectNode) mapper.readTree(OpenRouterCatalogueSyncIT.fixture("endpoints_generic.json"));
		ObjectNode ep = (ObjectNode) clash.path("data").path("endpoints").get(0);
		ep.put("model_id", "liquid/lfm-3-1.7b");
		ep.put("tag", "reka/bf16");
		FAKE.stubFor(get(urlPathMatching("/api/v1/models/.+/endpoints")).atPriority(3)
			.willReturn(OpenRouterCatalogueSyncIT.json(clash.toString())));
		serveLfm();

		run("endpoints", false, false);
		SyncRun forced = run("endpoints", false, true);

		assertThat(jdbc.sql("SELECT model_id FROM endpoints WHERE external_tag = 'reka/bf16'").query(UUID.class).single())
			.isEqualTo(jdbc.sql("SELECT id FROM models WHERE slug = 'liquid/lfm-3-1.7b'").query(UUID.class).single());
		assertThat(forced.updatedCount()).isZero();   // stable: no flip-flopping between models
	}

	@Test
	void anEndpointOfAnUnknownModelIsNeverMovedToAnotherModelInALaterRun() throws Exception {
		// Run 1: the endpoint (stating an UNKNOWN model id) appears only in the lfm list → linked to lfm's model.
		ObjectNode lfmWithShared = lfmEndpoints.deepCopy();
		ObjectNode shared = (ObjectNode) lfmWithShared.path("data").path("endpoints").get(0).deepCopy();
		shared.put("model_id", "unknown/not-listed");
		shared.put("tag", "shared/fp8");
		((tools.jackson.databind.node.ArrayNode) lfmWithShared.path("data").path("endpoints")).add(shared);
		FAKE.stubFor(get(urlEqualTo(LFM_DETAILS)).atPriority(1).willReturn(OpenRouterCatalogueSyncIT.json(lfmWithShared.toString())));
		run("endpoints", false, false);
		UUID lfmModel = jdbc.sql("SELECT id FROM models WHERE slug = 'liquid/lfm-3-1.7b'").query(UUID.class).single();
		assertThat(jdbc.sql("SELECT model_id FROM endpoints WHERE external_tag = 'shared/fp8'").query(UUID.class).single())
			.isEqualTo(lfmModel);

		// Run 2: the same endpoint now appears ONLY in another model's list, which is read first.
		serveLfm();
		ObjectNode otherList = (ObjectNode) mapper.readTree(OpenRouterCatalogueSyncIT.fixture("endpoints_generic.json"));
		((tools.jackson.databind.node.ArrayNode) otherList.path("data").path("endpoints")).add(shared);
		FAKE.stubFor(get(urlPathMatching("/api/v1/models/google/.+/endpoints")).atPriority(2)
			.willReturn(OpenRouterCatalogueSyncIT.json(otherList.toString())));
		SyncRun second = run("endpoints", false, true);

		assertThat(itemCodes(second.id())).contains("ENDPOINT_MODEL_CONFLICT");
		assertThat(jdbc.sql("SELECT model_id FROM endpoints WHERE external_tag = 'shared/fp8'").query(UUID.class).single())
			.isEqualTo(lfmModel);   // never silently moved
	}

	@Test
	void notFoundIsSkippedButAServerErrorMakesTheRunPartial() throws Exception {
		FAKE.stubFor(get(urlEqualTo(LFM_DETAILS)).atPriority(1).willReturn(aResponse().withStatus(404)));
		SyncRun notFound = run("endpoints", false, false);
		assertThat(notFound.status()).isEqualTo(SyncStatus.SUCCEEDED);
		assertThat(itemCodes(notFound.id())).contains("ENDPOINTS_NOT_FOUND");

		FAKE.stubFor(get(urlEqualTo(LFM_DETAILS)).atPriority(1).willReturn(aResponse().withStatus(500)));
		SyncRun broken = run("endpoints", false, true);
		assertThat(broken.status()).isEqualTo(SyncStatus.PARTIALLY_SUCCEEDED);
		assertThat(broken.failedCount()).isEqualTo(1);
		assertThat(itemCodes(broken.id())).contains("HTTP_SERVER_ERROR");
	}
}
