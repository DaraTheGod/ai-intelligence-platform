package com.aiplatform.sources;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** P-3: benchmark / Artificial Analysis data never survives sanitizing, at any depth. */
class PayloadSanitizerTest {

	private final JsonMapper mapper = JsonMapper.builder().build();

	@Test
	void removesTopLevelBenchmarksLikeInRealOpenRouterModels() {
		// Shape taken from a real anonymous OpenRouter /models response (2026-12-01), values shortened.
		JsonNode in = mapper.readTree("""
				{"id":"x/y","name":"Y","benchmarks":{"design_arena":[],"artificial_analysis":{"intelligence_index":23.4}},
				 "pricing":{"prompt":"0.00000006"}}""");

		PayloadSanitizer.Sanitized out = PayloadSanitizer.sanitize(in);

		assertThat(out.payload().has("benchmarks")).isFalse();
		assertThat(out.payload().toString()).doesNotContain("artificial_analysis").doesNotContain("intelligence_index");
		assertThat(out.payload().path("pricing").path("prompt").asString()).isEqualTo("0.00000006");
		assertThat(out.removedPaths()).containsExactly("$.benchmarks");
	}

	@Test
	void removesNestedForbiddenKeysInsideObjectsAndArrays() {
		JsonNode in = mapper.readTree("""
				{"data":[{"id":"a","meta":{"artificial_analysis":{"x":1}}},{"id":"b","benchmarks":[1,2]}]}""");

		PayloadSanitizer.Sanitized out = PayloadSanitizer.sanitize(in);

		assertThat(out.payload().toString()).doesNotContain("artificial_analysis").doesNotContain("benchmarks");
		assertThat(out.removedPaths()).containsExactlyInAnyOrder("$.data[0].meta.artificial_analysis", "$.data[1].benchmarks");
	}

	@Test
	void doesNotModifyTheInputAndKeepsCleanPayloadsIdentical() {
		JsonNode in = mapper.readTree("{\"id\":\"a\",\"benchmarks\":{}}");
		PayloadSanitizer.sanitize(in);
		assertThat(in.has("benchmarks")).isTrue();   // original untouched

		JsonNode clean = mapper.readTree("{\"id\":\"a\",\"name\":\"A\"}");
		PayloadSanitizer.Sanitized out = PayloadSanitizer.sanitize(clean);
		assertThat(out.payload()).isEqualTo(clean);
		assertThat(out.removedPaths()).isEmpty();
	}
}
