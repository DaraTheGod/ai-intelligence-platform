package com.aiplatform.sources;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.aiplatform.sources.ClaimWriter.Claim;
import com.aiplatform.sources.ClaimWriter.Subject;
import com.aiplatform.sources.ClaimWriter.SubjectType;
import com.aiplatform.sources.SourceRecordWriter.SourceRecordInput;
import com.aiplatform.support.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Field-level provenance with history: insert, unchanged, change, removal; conflicts stay visible. */
@IntegrationTest
class ClaimWriterIT {

	@Autowired
	ClaimWriter claims;

	@Autowired
	SourceRecordWriter records;

	@Autowired
	SourceRepository sources;

	@Autowired
	JdbcClient jdbc;

	@Autowired
	JsonMapper mapper;

	UUID huggingface;
	UUID recordId;
	Subject model;
	final Instant t1 = Instant.parse("2026-12-01T10:00:00Z");
	final Instant t2 = Instant.parse("2026-12-02T10:00:00Z");
	final Instant t3 = Instant.parse("2026-12-03T10:00:00Z");

	@BeforeEach
	void setUp() {
		jdbc.sql("TRUNCATE field_claims, source_records, models CASCADE").update();
		huggingface = sources.requireId("huggingface");
		UUID modelId = jdbc.sql("INSERT INTO models (slug, display_name) VALUES ('qwen/qwen3-14b', 'Qwen3-14B') RETURNING id")
			.query(UUID.class).single();
		model = new Subject(SubjectType.MODEL, modelId);
		recordId = records.upsert(new SourceRecordInput(huggingface, "hf_model", "Qwen/Qwen3-14B", null,
				mapper.readTree("{\"id\":\"Qwen/Qwen3-14B\"}"), t1, null, 1, null)).id();
	}

	private WriteOutcome claim(String path, String json, Instant at) {
		JsonNode value = json == null ? null : mapper.readTree(json);
		return claims.write(new Claim(model, "license", value, huggingface, recordId, path, at));
	}

	private List<Map<String, Object>> history(String path) {
		return jdbc.sql("""
				SELECT value::text AS v, superseded_at FROM field_claims
				WHERE model_id = ? AND source_path = ? ORDER BY observed_at""")
			.params(model.id(), path).query().listOfRows();
	}

	@Test
	void insertThenUnchangedThenChangeKeepsHistory() {
		assertThat(claim("$.cardData.license", "\"apache-2.0\"", t1)).isEqualTo(WriteOutcome.INSERTED);
		assertThat(claim("$.cardData.license", "\"apache-2.0\"", t2)).isEqualTo(WriteOutcome.UNCHANGED);
		assertThat(claim("$.cardData.license", "\"mit\"", t3)).isEqualTo(WriteOutcome.UPDATED);

		List<Map<String, Object>> rows = history("$.cardData.license");
		assertThat(rows).hasSize(2);
		assertThat(rows.get(0).get("v")).isEqualTo("\"apache-2.0\"");
		assertThat(rows.get(0).get("superseded_at")).isNotNull();   // old value kept, closed
		assertThat(rows.get(1).get("v")).isEqualTo("\"mit\"");
		assertThat(rows.get(1).get("superseded_at")).isNull();      // current value
	}

	@Test
	void missingValueClosesTheClaimSoTheFieldBecomesUnknown() {
		claim("$.cardData.license", "\"apache-2.0\"", t1);
		assertThat(claim("$.cardData.license", null, t2)).isEqualTo(WriteOutcome.REMOVED);
		assertThat(claim("$.cardData.license", "null", t3)).isEqualTo(WriteOutcome.NONE);
		Integer current = jdbc.sql("SELECT count(*) FROM field_claims WHERE superseded_at IS NULL").query(Integer.class).single();
		assertThat(current).isZero();
	}

	@Test
	void objectValuesWithDifferentKeyOrderAreUnchanged() {
		claim("$.x", "{\"a\":1,\"b\":2}", t1);
		assertThat(claim("$.x", "{\"b\":2,\"a\":1}", t2)).isEqualTo(WriteOutcome.UNCHANGED);
	}

	@Test
	void disagreeingPlacesShowUpAsAConflictAndBothValuesAreKept() {
		claim("$.cardData.license", "\"apache-2.0\"", t1);
		claim("$.tags[license:*]", "\"mit\"", t1);
		Integer conflicts = jdbc.sql("SELECT count(*) FROM field_conflicts_v WHERE subject_id = ?")
			.param(model.id()).query(Integer.class).single();
		assertThat(conflicts).isEqualTo(1);
	}
}
