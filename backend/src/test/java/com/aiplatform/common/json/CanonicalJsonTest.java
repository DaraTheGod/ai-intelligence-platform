package com.aiplatform.common.json;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The fingerprint depends only on content, so re-fetching identical data is detected as "unchanged". */
class CanonicalJsonTest {

	private final JsonMapper mapper = JsonMapper.builder().build();

	@Test
	void keyOrderDoesNotChangeTheFingerprint() {
		JsonNode a = mapper.readTree("{\"b\":1,\"a\":{\"y\":[1,2],\"x\":\"s\"}}");
		JsonNode b = mapper.readTree("{\"a\":{\"x\":\"s\",\"y\":[1,2]},\"b\":1}");
		assertThat(CanonicalJson.sha256(a)).isEqualTo(CanonicalJson.sha256(b)).hasSize(64).matches("[0-9a-f]{64}");
		assertThat(CanonicalJson.toCanonicalString(a)).isEqualTo("{\"a\":{\"x\":\"s\",\"y\":[1,2]},\"b\":1}");
	}

	@Test
	void anyContentChangeChangesTheFingerprint() {
		JsonNode a = mapper.readTree("{\"price\":\"0.00000006\"}");
		JsonNode b = mapper.readTree("{\"price\":\"0.00000007\"}");
		assertThat(CanonicalJson.sha256(a)).isNotEqualTo(CanonicalJson.sha256(b));
	}

	@Test
	void arrayOrderIsSignificant() {
		JsonNode a = mapper.readTree("[1,2]");
		JsonNode b = mapper.readTree("[2,1]");
		assertThat(CanonicalJson.sameContent(a, b)).isFalse();
	}

	@Test
	void priceStringsArePreservedExactly() {
		JsonNode a = mapper.readTree("{\"p\":\"0.000000012345678901\"}");
		assertThat(CanonicalJson.toCanonicalString(a)).contains("0.000000012345678901");
	}
}
