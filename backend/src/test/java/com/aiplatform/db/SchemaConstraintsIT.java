package com.aiplatform.db;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.UUID;

import com.aiplatform.support.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Integration test: the database itself enforces the rules from the approved plan, so that even a
 * bug in application code cannot store invalid, duplicated or forbidden data.
 * Each test empties all non-seed tables first (the guarded aiplatform_test database only).
 */
@IntegrationTest
class SchemaConstraintsIT {

	private static final String SHA = "a".repeat(64);

	@Autowired
	JdbcClient jdbc;

	UUID openrouter;
	UUID huggingface;

	@BeforeEach
	void emptyNonSeedTables() {
		jdbc.sql("""
				TRUNCATE sync_run_items, sync_runs, endpoint_prices, field_claims, model_merge_log,
				         identity_match_candidates, external_ids, source_records, endpoints, model_lineage,
				         model_modalities, model_variants, models, providers, organizations CASCADE""").update();
		openrouter = sourceId("openrouter");
		huggingface = sourceId("huggingface");
	}

	// ---------------------------------------------------------------- helpers

	UUID sourceId(String key) {
		return jdbc.sql("SELECT id FROM sources WHERE source_key = ?").param(key).query(UUID.class).single();
	}

	UUID insertModel(String slug) {
		return jdbc.sql("INSERT INTO models (slug, display_name) VALUES (?, ?) RETURNING id")
			.params(slug, slug).query(UUID.class).single();
	}

	UUID insertProvider(String slug) {
		return jdbc.sql("INSERT INTO providers (slug, display_name) VALUES (?, ?) RETURNING id")
			.params(slug, slug).query(UUID.class).single();
	}

	UUID insertEndpoint(UUID model, String tag) {
		return jdbc.sql("""
				INSERT INTO endpoints (model_id, access_source_id, external_model_id, external_tag, provider_name_raw)
				VALUES (?, ?, 'x/y', ?, 'P') RETURNING id""")
			.params(model, openrouter, tag).query(UUID.class).single();
	}

	UUID insertSourceRecord(String payloadJson, String externalId) {
		return jdbc.sql("""
				INSERT INTO source_records (source_id, record_type, external_id, external_id_normalized,
				    retrieved_at, first_retrieved_at, raw_payload, payload_hash, normalization_version)
				VALUES (?, 'openrouter_model', ?, lower(btrim(?)), now(), now(), ?::jsonb, ?, 1) RETURNING id""")
			.params(openrouter, externalId, externalId, payloadJson, SHA).query(UUID.class).single();
	}

	static void violates(Runnable action) {
		assertThatThrownBy(action::run).isInstanceOf(DataIntegrityViolationException.class);
	}

	// ---------------------------------------------------------------- tests

	@Nested
	class SourcesAndSyncRuns {

		@Test
		void linkOnlySourceCannotBeEnabledForSync() {
			violates(() -> jdbc.sql("UPDATE sources SET sync_enabled = true WHERE source_key = 'artificial_analysis'").update());
		}

		@Test
		void onlyOneActiveRunPerSourceAndJob() {
			jdbc.sql("INSERT INTO sync_runs (source_id, job_type, status) VALUES (?, 'models', 'running')")
				.param(openrouter).update();
			violates(() -> jdbc.sql("INSERT INTO sync_runs (source_id, job_type, status) VALUES (?, 'models', 'queued')")
				.param(openrouter).update());
			// A different job of the same source is fine.
			assertThatCode(() -> jdbc.sql("INSERT INTO sync_runs (source_id, job_type, status) VALUES (?, 'endpoints', 'running')")
				.param(openrouter).update()).doesNotThrowAnyException();
		}

		@Test
		void finishedRunMustHaveFinishTime() {
			violates(() -> jdbc.sql("INSERT INTO sync_runs (source_id, job_type, status) VALUES (?, 'models', 'succeeded')")
				.param(openrouter).update());
		}
	}

	@Nested
	class ModelsAndIdentity {

		@Test
		void modelSlugMustBeLowercaseNamespaceSlashName() {
			violates(() -> insertModel("Qwen/Qwen3-14B"));
			violates(() -> insertModel("no-namespace"));
			assertThatCode(() -> insertModel("qwen/qwen3-14b")).doesNotThrowAnyException();
		}

		@Test
		void modelSlugIsUnique() {
			insertModel("a/b");
			violates(() -> insertModel("a/b"));
		}

		@Test
		void modelCannotBeMergedIntoItself() {
			UUID m = insertModel("a/b");
			violates(() -> jdbc.sql("UPDATE models SET merged_into_model_id = id WHERE id = ?").param(m).update());
		}

		@Test
		void lineageCannotPointToItself() {
			UUID m = insertModel("a/b");
			violates(() -> jdbc.sql("""
					INSERT INTO model_lineage (child_model_id, parent_model_id, relation, evidence, source_id)
					VALUES (?, ?, 'finetune', 'hf_base_model_tag', ?)""").params(m, m, huggingface).update());
		}

		@Test
		void externalIdMustTargetExactlyOneEntity() {
			UUID m = insertModel("a/b");
			UUID p = insertProvider("p");
			// zero targets
			violates(() -> jdbc.sql("""
					INSERT INTO external_ids (source_id, id_type, external_id, external_id_normalized)
					VALUES (?, 'hf_repo_id', 'A/B', 'a/b')""").param(huggingface).update());
			// two targets
			violates(() -> jdbc.sql("""
					INSERT INTO external_ids (source_id, id_type, external_id, external_id_normalized, model_id, provider_id)
					VALUES (?, 'hf_repo_id', 'A/B', 'a/b', ?, ?)""").params(huggingface, m, p).update());
		}

		@Test
		void externalIdIsUniquePerSourceTypeAndNormalizedValue() {
			UUID m1 = insertModel("a/b");
			UUID m2 = insertModel("c/d");
			jdbc.sql("""
					INSERT INTO external_ids (source_id, id_type, external_id, external_id_normalized, model_id)
					VALUES (?, 'hf_repo_id', 'Qwen/Qwen3-14B', 'qwen/qwen3-14b', ?)""").params(huggingface, m1).update();
			// Same id with different casing must NOT become a second identity.
			violates(() -> jdbc.sql("""
					INSERT INTO external_ids (source_id, id_type, external_id, external_id_normalized, model_id)
					VALUES (?, 'hf_repo_id', 'qwen/QWEN3-14b', 'qwen/qwen3-14b', ?)""").params(huggingface, m2).update());
		}

		@Test
		void normalizedIdMustReallyBeNormalized() {
			UUID m = insertModel("a/b");
			violates(() -> jdbc.sql("""
					INSERT INTO external_ids (source_id, id_type, external_id, external_id_normalized, model_id)
					VALUES (?, 'hf_repo_id', 'Qwen/Qwen3-14B', 'Qwen/Qwen3-14B', ?)""").params(huggingface, m).update());
		}

		@Test
		void candidatePairIsOrderedAndUnique() {
			UUID x = insertModel("a/x");
			UUID y = insertModel("a/y");
			// Ask PostgreSQL which UUID is smaller (its ordering differs from Java's UUID.compareTo).
			UUID pgLow = jdbc.sql("SELECT LEAST(?::uuid, ?::uuid)").params(x, y).query(UUID.class).single();
			UUID pgHigh = pgLow.equals(x) ? y : x;
			String sql = """
					INSERT INTO identity_match_candidates (model_a_id, model_b_id, reason, evidence)
					VALUES (?, ?, 'similar_name_same_creator', '{}'::jsonb)""";
			violates(() -> jdbc.sql(sql).params(pgHigh, pgLow).update());   // wrong order
			jdbc.sql(sql).params(pgLow, pgHigh).update();
			violates(() -> jdbc.sql(sql).params(pgLow, pgHigh).update());   // duplicate pair
		}

		@Test
		void decidedCandidateNeedsDecisionTimeAndDecider() {
			UUID x = insertModel("a/x");
			UUID y = insertModel("a/y");
			UUID pgLow = jdbc.sql("SELECT LEAST(?::uuid, ?::uuid)").params(x, y).query(UUID.class).single();
			UUID pgHigh = pgLow.equals(x) ? y : x;
			violates(() -> jdbc.sql("""
					INSERT INTO identity_match_candidates (model_a_id, model_b_id, reason, evidence, status)
					VALUES (?, ?, 'other', '{}'::jsonb, 'confirmed')""").params(pgLow, pgHigh).update());
		}
	}

	@Nested
	class ProvenanceAndArtificialAnalysis {

		@Test
		void rawPayloadWithBenchmarksIsRejected() {
			violates(() -> insertSourceRecord("{\"id\":\"a/b\",\"benchmarks\":{}}", "a/b"));
		}

		@Test
		void rawPayloadContainingArtificialAnalysisAnywhereIsRejected() {
			violates(() -> insertSourceRecord("{\"id\":\"a/b\",\"x\":{\"artificial_analysis\":{\"intelligence_index\":1}}}", "a/b"));
		}

		@Test
		void cleanPayloadIsAccepted() {
			assertThatCode(() -> insertSourceRecord("{\"id\":\"a/b\",\"name\":\"B\"}", "a/b")).doesNotThrowAnyException();
		}

		@Test
		void claimsMustHaveARealValueAndOneCurrentClaimPerSourceAndPath() {
			UUID m = insertModel("a/b");
			UUID rec = insertSourceRecord("{\"id\":\"a/b\"}", "a/b");
			String sql = """
					INSERT INTO field_claims (subject_type, model_id, field_key, value, source_id, source_record_id, source_path, observed_at)
					VALUES ('model', ?, 'context_length', ?::jsonb, ?, ?, '$.context_length', now())""";
			violates(() -> jdbc.sql(sql).params(m, "null", openrouter, rec).update());   // unknown = no claim, not JSON null
			jdbc.sql(sql).params(m, "131072", openrouter, rec).update();
			violates(() -> jdbc.sql(sql).params(m, "65536", openrouter, rec).update());  // second CURRENT claim
		}

		@Test
		void claimSubjectTypeMustMatchItsForeignKey() {
			UUID m = insertModel("a/b");
			UUID rec = insertSourceRecord("{\"id\":\"a/b\"}", "a/b");
			violates(() -> jdbc.sql("""
					INSERT INTO field_claims (subject_type, model_id, field_key, value, source_id, source_record_id, source_path, observed_at)
					VALUES ('provider', ?, 'name', '"x"'::jsonb, ?, ?, '$.name', now())""").params(m, openrouter, rec).update());
		}

		@Test
		void conflictViewShowsDisagreeingCurrentClaims() {
			UUID m = insertModel("a/b");
			UUID rec = insertSourceRecord("{\"id\":\"a/b\"}", "a/b");
			String sql = """
					INSERT INTO field_claims (subject_type, model_id, field_key, value, source_id, source_record_id, source_path, observed_at)
					VALUES ('model', ?, 'license', ?::jsonb, ?, ?, ?, now())""";
			jdbc.sql(sql).params(m, "\"apache-2.0\"", huggingface, rec, "$.cardData.license").update();
			jdbc.sql(sql).params(m, "\"mit\"", huggingface, rec, "$.tags[license:*]").update();
			Integer conflicts = jdbc.sql("SELECT count(*) FROM field_conflicts_v WHERE subject_id = ? AND field_key = 'license'")
				.param(m).query(Integer.class).single();
			assertThat(conflicts).isEqualTo(1);
		}
	}

	@Nested
	class EndpointsAndPrices {

		@Test
		void endpointIsUniquePerAccessSourceModelIdAndTag() {
			UUID m = insertModel("a/b");
			insertEndpoint(m, "prov/fp8");
			violates(() -> insertEndpoint(m, "prov/fp8"));
		}

		@Test
		void exactDecimalPricesArePreservedWithoutRounding() {
			UUID e = insertEndpoint(insertModel("a/b"), "prov/fp8");
			jdbc.sql("""
					INSERT INTO endpoint_prices (endpoint_id, component, component_raw, unit, amount, raw_value, valid_from)
					VALUES (?, 'prompt', 'prompt', 'per_token', ?::numeric, '0.000000012345678901', now())""")
				.params(e, "0.000000012345678901").update();
			BigDecimal stored = jdbc.sql("SELECT amount FROM endpoint_prices WHERE endpoint_id = ?").param(e)
				.query(BigDecimal.class).single();
			assertThat(stored).isEqualByComparingTo("0.000000012345678901");
			assertThat(stored.toPlainString()).isEqualTo("0.000000012345678901");
		}

		@Test
		void onlyOneCurrentPricePerComponentAndTier() {
			UUID e = insertEndpoint(insertModel("a/b"), "prov/fp8");
			String sql = """
					INSERT INTO endpoint_prices (endpoint_id, component, component_raw, unit, amount, raw_value, tier_min_prompt_tokens, valid_from)
					VALUES (?, 'prompt', 'prompt', 'per_token', 0.000001, '0.000001', ?, now())""";
			jdbc.sql(sql).params(e, null).update();
			violates(() -> jdbc.sql(sql).params(e, null).update());
			// A different tier is a separate current price.
			assertThatCode(() -> jdbc.sql(sql).params(e, 272000L).update()).doesNotThrowAnyException();
		}

		@Test
		void timeConditionsArePartOfTheOneCurrentPriceRule() {   // V8 (P-14)
			UUID e = insertEndpoint(insertModel("a/b"), "prov/fp8");
			String sql = """
					INSERT INTO endpoint_prices (endpoint_id, component, component_raw, unit, amount, raw_value, tier_conditions, valid_from)
					VALUES (?, 'prompt', 'prompt', 'per_token', 0.000001, '0.000001', ?::jsonb, now())""";
			jdbc.sql(sql).params(e, null).update();
			jdbc.sql(sql).params(e, "{\"utc_start\":1400,\"utc_end\":0}").update();          // different condition: allowed
			jdbc.sql(sql).params(e, "{\"utc_start\":0,\"utc_end\":1400}").update();
			violates(() -> jdbc.sql(sql).params(e, "{\"utc_end\":0,\"utc_start\":1400}").update());   // same condition, other key order
			violates(() -> jdbc.sql(sql).params(e, "{}").update());                           // empty object is not a condition
			violates(() -> jdbc.sql(sql).params(e, "[1400,0]").update());                     // must be an object
			String stored = jdbc.sql("SELECT tier_conditions::text FROM endpoint_prices WHERE (tier_conditions->>'utc_start') = '1400'")
				.query(String.class).single();
			assertThat(stored).isEqualTo("{\"utc_end\": 0, \"utc_start\": 1400}");   // exact values preserved
		}

		@Test
		void variablePriceCannotHaveAnAmountAndPricesCannotBeNegative() {
			UUID e = insertEndpoint(insertModel("a/b"), "prov/fp8");
			violates(() -> jdbc.sql("""
					INSERT INTO endpoint_prices (endpoint_id, component, component_raw, unit, amount, raw_value, is_variable, valid_from)
					VALUES (?, 'prompt', 'prompt', 'per_token', 1, '-1', true, now())""").param(e).update());
			violates(() -> jdbc.sql("""
					INSERT INTO endpoint_prices (endpoint_id, component, component_raw, unit, amount, raw_value, valid_from)
					VALUES (?, 'prompt', 'prompt', 'per_token', -1, '-1', now())""").param(e).update());
		}
	}
}
