package com.aiplatform.db;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import com.aiplatform.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Integration test: all migrations apply cleanly to an EMPTY database (the guarded test database is
 * wiped and rebuilt before tests), the expected tables/view exist, and the source registry is seeded.
 */
@IntegrationTest
class SchemaMigrationIT {

	static final List<String> EXPECTED_TABLES = List.of(
			"sources", "sync_runs", "sync_run_items",
			"organizations", "providers",
			"models", "model_variants", "model_lineage", "model_modalities",
			"external_ids", "source_records",
			"field_claims", "identity_match_candidates", "model_merge_log",
			"endpoints", "endpoint_prices");

	@Autowired
	JdbcClient jdbc;

	@Test
	void allMigrationsAppliedSuccessfullyInOrder() {
		List<String> versions = jdbc.sql("""
				SELECT version FROM flyway_schema_history
				WHERE success AND version IS NOT NULL ORDER BY installed_rank""")
			.query(String.class).list();
		assertThat(versions).containsExactly("1", "2", "3", "4", "5", "6", "7", "8", "9");
		Integer failed = jdbc.sql("SELECT count(*) FROM flyway_schema_history WHERE NOT success")
			.query(Integer.class).single();
		assertThat(failed).isZero();
	}

	@Test
	void allSixteenTablesAndTheConflictViewExist() {
		List<String> tables = jdbc.sql("""
				SELECT table_name FROM information_schema.tables
				WHERE table_schema = 'public' AND table_type = 'BASE TABLE' AND table_name <> 'flyway_schema_history'""")
			.query(String.class).list();
		assertThat(tables).containsExactlyInAnyOrderElementsOf(EXPECTED_TABLES);

		List<String> views = jdbc.sql("SELECT table_name FROM information_schema.views WHERE table_schema = 'public'")
			.query(String.class).list();
		assertThat(views).containsExactly("field_conflicts_v");
	}

	@Test
	void sourceRegistryIsSeededAndArtificialAnalysisIsLinkOnly() {
		List<Map<String, Object>> rows = jdbc.sql(
				"SELECT source_key, reuse_status, sync_enabled FROM sources ORDER BY source_key")
			.query().listOfRows();
		assertThat(rows).hasSize(3);
		assertThat(rows).extracting(r -> r.get("source_key"))
			.containsExactly("artificial_analysis", "huggingface", "openrouter");
		Map<String, Object> aa = rows.get(0);
		assertThat(aa.get("reuse_status")).isEqualTo("link_only");
		assertThat(aa.get("sync_enabled")).isEqualTo(false);
	}
}
