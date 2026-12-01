package com.aiplatform.integrations.huggingface;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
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

/** Hugging Face dry run against a FAKE Hub: counts per organization, selection, derivatives excluded, nothing written. */
@IntegrationTest
class HuggingFaceDryRunIT {

	static final WireMockServer FAKE_HUB = new WireMockServer(options().dynamicPort().bindAddress("127.0.0.1"));
	static {
		FAKE_HUB.start();
	}

	@DynamicPropertySource
	static void props(DynamicPropertyRegistry r) {
		r.add("app.sources.huggingface.base-url", () -> FAKE_HUB.baseUrl() + "/api");
		r.add("app.sources.huggingface.organizations", () -> "Qwen,NoSuchOrg");
		r.add("app.http.initial-backoff", () -> "10ms");
	}

	@AfterAll
	static void stop() {
		FAKE_HUB.stop();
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
	void setUp() throws Exception {
		jdbc.sql("TRUNCATE sync_run_items, sync_runs, source_records, models, model_variants, organizations CASCADE").update();
		FAKE_HUB.resetAll();
		FAKE_HUB.stubFor(get(urlPathEqualTo("/api/models")).atPriority(10)
			.willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json").withBody("[]")));
		FAKE_HUB.stubFor(get(urlPathEqualTo("/api/models")).atPriority(1)
			.withQueryParam("author", equalTo("Qwen")).withQueryParam("pipeline_tag", equalTo("text-generation"))
			.willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
				.withBody(HuggingFaceNormalizerTest.fixture("list_qwen_text_generation.json"))));
	}

	SyncRun run(boolean dryRun) throws InterruptedException {
		UUID id = orchestrator.start("huggingface", "models", dryRun, false);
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

	@Test
	void dryRunCountsPerOrganizationExcludesDerivativesAndWritesNothing() throws Exception {
		SyncRun r = run(true);

		assertThat(r.status()).isEqualTo(SyncStatus.SUCCEEDED);
		JsonNode report = mapper.readTree(r.dryRunReport());
		assertThat(report.path("organizations").path("Qwen").path("listed").asInt()).isEqualTo(4);
		assertThat(report.path("organizations").path("Qwen").path("selected").asInt()).isEqualTo(3);
		assertThat(report.path("organizations").path("Qwen").path("excluded_derivatives").asInt()).isEqualTo(1);
		assertThat(report.path("selected").asInt()).isEqualTo(3);
		assertThat(report.path("excluded_derivatives").asInt()).isEqualTo(1);
		assertThat(report.path("licenses").path("apache-2.0").asInt()).isEqualTo(3);
		assertThat(report.path("selection_rule").path("min_downloads_last_30_days").asLong()).isEqualTo(5000);
		assertThat(report.path("organizations").path("NoSuchOrg").path("listed").asInt()).isZero();
		assertThat(runs.findItems(r.id())).extracting(SyncRunRepository.SyncRunItem::errorCode)
			.contains("ORGANIZATION_HAS_NO_MATCHING_REPOS");
		assertThat(jdbc.sql("SELECT count(*) FROM models").query(Integer.class).single()).isZero();
		assertThat(jdbc.sql("SELECT count(*) FROM source_records").query(Integer.class).single()).isZero();
	}

	@Test
	void reposBelowTheDownloadThresholdAreNotSelected() throws Exception {
		tools.jackson.databind.node.ArrayNode repos = (tools.jackson.databind.node.ArrayNode)
				mapper.readTree(HuggingFaceNormalizerTest.fixture("list_qwen_text_generation.json"));
		((tools.jackson.databind.node.ObjectNode) repos.get(1)).put("downloads", 4999);   // Qwen3-14B: just below
		((tools.jackson.databind.node.ObjectNode) repos.get(2)).remove("downloads");     // Qwen3-0.6B: unknown
		FAKE_HUB.stubFor(get(urlPathEqualTo("/api/models")).atPriority(1)
			.withQueryParam("author", equalTo("Qwen")).withQueryParam("pipeline_tag", equalTo("text-generation"))
			.willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json").withBody(repos.toString())));

		JsonNode report = mapper.readTree(run(true).dryRunReport());

		assertThat(report.path("selected").asInt()).isEqualTo(1);
		assertThat(report.path("not_selected").asInt()).isEqualTo(2);   // unknown downloads never count as enough
		assertThat(report.path("selected_repos").get(0).path("repo").asString()).isEqualTo("Qwen/Qwen3-4B-Instruct-2507");
		assertThat(jdbc.sql("SELECT count(*) FROM source_records").query(Integer.class).single()).isZero();
	}

	@Test
	void downloadCountersAreNeverStored() {
		JsonNode stripped = HuggingFaceRepoImporter.withoutVolatileFields(
				mapper.readTree("{\"id\":\"a/b\",\"downloads\":5,\"likes\":2,\"downloadsAllTime\":9,\"sha\":\"x\"}"));
		assertThat(stripped.toString()).isEqualTo("{\"id\":\"a/b\",\"sha\":\"x\"}");
	}

	@Test
	void realImportIsRefusedWithoutTheOwnersApprovalFlag() throws Exception {
		SyncRun r = run(false);

		assertThat(r.status()).isEqualTo(SyncStatus.FAILED);
		assertThat(r.errorSummary()).startsWith("NOT_ALLOWED_YET");
		assertThat(FAKE_HUB.getAllServeEvents()).isEmpty();   // refused before any request
		assertThat(jdbc.sql("SELECT count(*) FROM models").query(Integer.class).single()).isZero();
	}
}
