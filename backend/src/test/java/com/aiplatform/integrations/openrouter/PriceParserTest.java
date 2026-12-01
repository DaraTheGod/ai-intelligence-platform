package com.aiplatform.integrations.openrouter;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;

import com.aiplatform.catalogue.PriceRepository.PriceRow;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class PriceParserTest {

	private final JsonMapper mapper = JsonMapper.builder().build();

	private PriceParser.Parsed parse(String json) {
		return PriceParser.parse(mapper.readTree(json));
	}

	private PriceRow row(PriceParser.Parsed p, String raw, Long tier) {
		return p.rows().stream()
			.filter(r -> r.componentRaw().equals(raw) && java.util.Objects.equals(r.tierMinPromptTokens(), tier))
			.findFirst().orElseThrow();
	}

	@Test
	void exactDecimalsAndOriginalTextAreKept() {
		PriceParser.Parsed p = parse("{\"prompt\":\"0.00000006\",\"completion\":\"0.000000012345678901\"}");
		assertThat(row(p, "prompt", null).amount()).isEqualByComparingTo(new BigDecimal("0.00000006"));
		assertThat(row(p, "completion", null).amount().toPlainString()).isEqualTo("0.000000012345678901");
		assertThat(row(p, "prompt", null).rawValue()).isEqualTo("0.00000006");
		assertThat(p.problems()).isEmpty();
	}

	@Test
	void onlyDocumentedUnitsAreStatedOthersStayUnknown() {
		PriceParser.Parsed p = parse("""
				{"prompt":"1","completion":"1","request":"1","image":"1","input_cache_read":"1","web_search":"1","discount":0}""");
		assertThat(row(p, "prompt", null).unit()).isEqualTo("per_token");
		assertThat(row(p, "completion", null).unit()).isEqualTo("per_token");
		assertThat(row(p, "request", null).unit()).isEqualTo("per_request");
		assertThat(row(p, "image", null).unit()).isEqualTo("unknown");
		assertThat(row(p, "input_cache_read", null).unit()).isEqualTo("unknown");
		assertThat(row(p, "web_search", null).unit()).isEqualTo("unknown");
		assertThat(row(p, "discount", null).rawValue()).isEqualTo("0");   // numeric JSON value kept as text
	}

	@Test
	void minusOneMeansVariableNeverMinusOneDollar() {
		PriceRow r = row(parse("{\"prompt\":\"-1\"}"), "prompt", null);
		assertThat(r.variable()).isTrue();
		assertThat(r.amount()).isNull();
		assertThat(r.rawValue()).isEqualTo("-1");
	}

	@Test
	void tieredOverridesBecomeSeparateRows() {
		PriceParser.Parsed p = parse("""
				{"prompt":"0.000008","overrides":[{"min_prompt_tokens":272000,"prompt":"0.000016","completion":"0.00006"}]}""");
		assertThat(row(p, "prompt", null).amount()).isEqualByComparingTo("0.000008");
		assertThat(row(p, "prompt", 272000L).amount()).isEqualByComparingTo("0.000016");
		assertThat(row(p, "completion", 272000L).amount()).isEqualByComparingTo("0.00006");
		assertThat(p.rows()).hasSize(3);
	}

	@Test
	void garbageIsReportedNeverStoredAsZero() {
		PriceParser.Parsed p = parse("""
				{"prompt":"abc","completion":"-0.5","image":{},"audio":"","overrides":[{"prompt":"1"}]}""");
		assertThat(p.rows()).isEmpty();
		assertThat(p.problems()).hasSize(4);   // abc, -0.5, {}, tier without min_prompt_tokens
	}

	@Test
	void unknownComponentKeysAreKeptAsOther() {
		PriceRow r = row(parse("{\"video_second\":\"0.1\"}"), "video_second", null);
		assertThat(r.component()).isEqualTo("other");
		assertThat(r.unit()).isEqualTo("unknown");
	}

	@Test
	void volatileMeasurementsAreRemovedFromStoredEndpointPayloads() {
		JsonNode body = mapper.readTree("""
				{"data":{"endpoints":[{"tag":"a/fp8","uptime_last_5m":100,"latency_last_30m":{"p50":1},
				 "throughput_last_30m":{"p50":2},"perf_last_30m_by_workload":{},"pricing":{"prompt":"1"}}]}}""");
		JsonNode cleaned = OpenRouterEndpointsJob.withoutVolatileFields(body);
		assertThat(cleaned.toString()).doesNotContain("uptime").doesNotContain("latency").doesNotContain("throughput")
			.doesNotContain("perf_").contains("a/fp8").contains("pricing");
		assertThat(body.toString()).contains("uptime");   // original untouched
	}

	@Test
	void detailsPathIsUsedAsGivenAndValidated() {
		assertThat(OpenRouterClient.relativeToBase("/api/v1/models/liquid/lfm-3-1.7b-20261106/endpoints"))
			.isEqualTo("/models/liquid/lfm-3-1.7b-20261106/endpoints");
		org.assertj.core.api.Assertions.assertThatThrownBy(() -> OpenRouterClient.relativeToBase("https://evil.example/x"))
			.isInstanceOf(com.aiplatform.common.http.ExternalCallException.class);
		org.assertj.core.api.Assertions.assertThatThrownBy(() -> OpenRouterClient.relativeToBase("/api/v1/../../x"))
			.isInstanceOf(com.aiplatform.common.http.ExternalCallException.class);
	}
}
