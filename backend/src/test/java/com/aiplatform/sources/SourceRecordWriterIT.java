package com.aiplatform.sources;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;

import com.aiplatform.sources.SourceRecordWriter.SourceRecordInput;
import com.aiplatform.sources.SourceRecordWriter.StoredRecord;
import com.aiplatform.support.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Raw payload storage: sanitized, fingerprinted, idempotent. */
@IntegrationTest
class SourceRecordWriterIT {

	@Autowired
	SourceRecordWriter writer;

	@Autowired
	SourceRepository sources;

	@Autowired
	JdbcClient jdbc;

	@Autowired
	JsonMapper mapper;

	UUID openrouter;
	final Instant t1 = Instant.parse("2026-12-01T10:00:00Z");
	final Instant t2 = Instant.parse("2026-12-02T10:00:00Z");

	@BeforeEach
	void clean() {
		jdbc.sql("TRUNCATE field_claims, source_records CASCADE").update();
		openrouter = sources.requireId("openrouter");
	}

	private StoredRecord store(String externalId, String json, Instant at) {
		JsonNode payload = mapper.readTree(json);
		return writer.upsert(new SourceRecordInput(openrouter, "openrouter_model", externalId,
				"https://openrouter.ai/api/v1/models", payload, at, null, 1, null));
	}

	@Test
	void firstTimeInsertsThenSameContentIsUnchangedThenChangeIsUpdated() {
		StoredRecord first = store("Qwen/Qwen3-14B", "{\"id\":\"qwen/qwen3-14b\",\"b\":1,\"a\":2}", t1);
		// Same content, different key order and different id casing: still the same record, unchanged.
		StoredRecord again = store("qwen/qwen3-14b", "{\"a\":2,\"id\":\"qwen/qwen3-14b\",\"b\":1}", t2);
		StoredRecord changed = store("qwen/qwen3-14b", "{\"a\":3,\"id\":\"qwen/qwen3-14b\",\"b\":1}", t2);

		assertThat(first.outcome()).isEqualTo(WriteOutcome.INSERTED);
		assertThat(again.outcome()).isEqualTo(WriteOutcome.UNCHANGED);
		assertThat(again.id()).isEqualTo(first.id());
		assertThat(changed.outcome()).isEqualTo(WriteOutcome.UPDATED);
		assertThat(changed.id()).isEqualTo(first.id());
		assertThat(jdbc.sql("SELECT count(*) FROM source_records").query(Integer.class).single()).isEqualTo(1);
	}

	@Test
	void unchangedRecordStillRefreshesLastRetrievedTimeButKeepsFirstRetrieved() {
		store("x/y", "{\"id\":\"x/y\"}", t1);
		store("x/y", "{\"id\":\"x/y\"}", t2);
		var times = jdbc.sql("SELECT first_retrieved_at, retrieved_at FROM source_records").query().singleRow();
		assertThat(times.get("first_retrieved_at").toString()).startsWith("2026-12-01");
		assertThat(times.get("retrieved_at").toString()).startsWith("2026-12-02");
	}

	@Test
	void benchmarksAreRemovedBeforeStorageAndDoNotAffectTheFingerprint() {
		StoredRecord withBenchmarks = store("x/y",
				"{\"id\":\"x/y\",\"benchmarks\":{\"artificial_analysis\":{\"intelligence_index\":23.4}}}", t1);
		StoredRecord without = store("x/y", "{\"id\":\"x/y\"}", t2);

		String stored = jdbc.sql("SELECT raw_payload::text FROM source_records").query(String.class).single();
		assertThat(stored).doesNotContain("benchmarks").doesNotContain("artificial_analysis");
		// Only the forbidden part differed, so after sanitizing the content is identical.
		assertThat(without.outcome()).isEqualTo(WriteOutcome.UNCHANGED);
		assertThat(without.payloadHash()).isEqualTo(withBenchmarks.payloadHash());
	}
}
