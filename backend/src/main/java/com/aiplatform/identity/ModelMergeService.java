package com.aiplatform.identity;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The owner's decision on an identity candidate (P-12: merges happen ONLY on owner confirmation).
 * <p>
 * <b>Confirm</b> merges the two models in one transaction: everything (variants, endpoints, identifiers, claims,
 * modalities, lineage, other pending candidates) is moved to the survivor; the merged row is kept with
 * {@code merged_into_model_id} so old links still resolve; the merge is logged with counts.
 * <b>Reject</b> records the decision; the pair is never suggested again.
 */
@Service
public class ModelMergeService {

	public static class CandidateNotPendingException extends RuntimeException {
		public CandidateNotPendingException(UUID id) {
			super("Identity candidate " + id + " does not exist or was already decided");
		}
	}

	public record MergeResult(UUID survivorId, UUID mergedId, Map<String, Integer> repointed) {
	}

	private record Candidate(UUID a, UUID b) {
	}

	private final JdbcClient jdbc;
	private final Clock clock;

	public ModelMergeService(JdbcClient jdbc, Clock clock) {
		this.jdbc = jdbc;
		this.clock = clock;
	}

	@Transactional
	public void reject(UUID candidateId, String decidedBy, String note) {
		int n = jdbc.sql("""
				UPDATE identity_match_candidates SET status = 'rejected', decided_at = ?, decided_by = ?, decision_note = ?
				WHERE id = ? AND status = 'pending'""").params(now(), decidedBy, note, candidateId).update();
		if (n == 0) {
			throw new CandidateNotPendingException(candidateId);
		}
	}

	@Transactional
	public MergeResult confirm(UUID candidateId, String decidedBy, String note) {
		Candidate c = jdbc.sql("SELECT model_a_id, model_b_id FROM identity_match_candidates WHERE id = ? AND status = 'pending' FOR UPDATE")
			.param(candidateId)
			.query((rs, n) -> new Candidate(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)))
			.optional().orElseThrow(() -> new CandidateNotPendingException(candidateId));

		// Survivor: the model OpenRouter knows (its slug is the preferred one); otherwise the older model.
		UUID survivor = jdbc.sql("""
				SELECT m.id FROM models m WHERE m.id IN (?, ?)
				ORDER BY EXISTS (SELECT 1 FROM model_variants v WHERE v.model_id = m.id AND v.variant_key LIKE 'openrouter:%') DESC,
				         m.created_at, m.slug LIMIT 1""")
			.params(c.a(), c.b()).query(UUID.class).single();
		UUID merged = survivor.equals(c.a()) ? c.b() : c.a();
		OffsetDateTime now = now();
		Map<String, Integer> counts = new LinkedHashMap<>();

		counts.put("model_variants", jdbc.sql("UPDATE model_variants SET model_id = ? WHERE model_id = ?").params(survivor, merged).update());
		counts.put("endpoints", jdbc.sql("UPDATE endpoints SET model_id = ? WHERE model_id = ?").params(survivor, merged).update());
		counts.put("external_ids", jdbc.sql("UPDATE external_ids SET model_id = ? WHERE model_id = ?").params(survivor, merged).update());

		// Claims: where both models have a CURRENT claim for the same field/source/place, the merged one is closed
		// first (both remain as history); then all claims move.
		jdbc.sql("""
				UPDATE field_claims c SET superseded_at = GREATEST(?::timestamptz, c.observed_at)
				WHERE c.model_id = ? AND c.superseded_at IS NULL AND EXISTS (
				    SELECT 1 FROM field_claims s WHERE s.model_id = ? AND s.superseded_at IS NULL
				      AND s.field_key = c.field_key AND s.source_id = c.source_id AND s.source_path = c.source_path)""")
			.params(now, merged, survivor).update();
		counts.put("field_claims", jdbc.sql("UPDATE field_claims SET model_id = ? WHERE model_id = ?").params(survivor, merged).update());

		counts.put("model_modalities", jdbc.sql("""
				INSERT INTO model_modalities (model_id, direction, modality, derived_from, raw_value)
				SELECT ?, direction, modality, derived_from, raw_value FROM model_modalities WHERE model_id = ?
				ON CONFLICT DO NOTHING""").params(survivor, merged).update());
		jdbc.sql("DELETE FROM model_modalities WHERE model_id = ?").param(merged).update();

		// Lineage: drop links that would become self-links or duplicates, then move the rest.
		jdbc.sql("""
				DELETE FROM model_lineage l WHERE (l.child_model_id = ? AND l.parent_model_id = ?)
				   OR (l.child_model_id = ? AND l.parent_model_id = ?)""").params(merged, survivor, survivor, merged).update();
		jdbc.sql("""
				DELETE FROM model_lineage l WHERE l.child_model_id = ? AND EXISTS (SELECT 1 FROM model_lineage s
				    WHERE s.child_model_id = ? AND s.parent_model_id = l.parent_model_id AND s.relation = l.relation)""")
			.params(merged, survivor).update();
		jdbc.sql("""
				DELETE FROM model_lineage l WHERE l.parent_model_id = ? AND EXISTS (SELECT 1 FROM model_lineage s
				    WHERE s.parent_model_id = ? AND s.child_model_id = l.child_model_id AND s.relation = l.relation)""")
			.params(merged, survivor).update();
		int lineage = jdbc.sql("UPDATE model_lineage SET child_model_id = ? WHERE child_model_id = ?").params(survivor, merged).update()
				+ jdbc.sql("UPDATE model_lineage SET parent_model_id = ? WHERE parent_model_id = ?").params(survivor, merged).update();
		counts.put("model_lineage", lineage);

		// Other pending candidates of the merged model now concern the survivor.
		List<UUID[]> others = jdbc.sql("""
				SELECT id, CASE WHEN model_a_id = ? THEN model_b_id ELSE model_a_id END AS other FROM identity_match_candidates
				WHERE status = 'pending' AND id <> ? AND (model_a_id = ? OR model_b_id = ?)""")
			.params(merged, candidateId, merged, merged)
			.query((rs, n) -> new UUID[] { rs.getObject("id", UUID.class), rs.getObject("other", UUID.class) }).list();
		int moved = 0;
		for (UUID[] o : others) {
			jdbc.sql("DELETE FROM identity_match_candidates WHERE id = ?").param(o[0]).update();
			if (!o[1].equals(survivor)) {
				moved += jdbc.sql("""
						INSERT INTO identity_match_candidates (model_a_id, model_b_id, reason, evidence)
						SELECT LEAST(?::uuid, ?::uuid), GREATEST(?::uuid, ?::uuid), reason, evidence
						FROM (SELECT 'other'::text AS reason, '{"note":"moved after merge"}'::jsonb AS evidence) x
						ON CONFLICT (model_a_id, model_b_id) DO NOTHING""").params(survivor, o[1], survivor, o[1]).update();
			}
		}
		counts.put("identity_candidates", moved);

		jdbc.sql("UPDATE models SET merged_into_model_id = ? WHERE merged_into_model_id = ?").params(survivor, merged).update();
		jdbc.sql("UPDATE models SET merged_into_model_id = ?, listing_status = 'not_seen' WHERE id = ?").params(survivor, merged).update();
		jdbc.sql("""
				UPDATE identity_match_candidates SET status = 'confirmed', decided_at = ?, decided_by = ?, decision_note = ?
				WHERE id = ?""").params(now, decidedBy, note, candidateId).update();

		StringBuilder json = new StringBuilder("{");
		counts.forEach((k, v) -> json.append(json.length() > 1 ? "," : "").append('"').append(k).append("\":").append(v));
		json.append('}');
		jdbc.sql("""
				INSERT INTO model_merge_log (survivor_model_id, merged_model_id, candidate_id, merged_at, merged_by, repointed)
				VALUES (?, ?, ?, ?, ?, ?::jsonb)""").params(survivor, merged, candidateId, now, decidedBy, json.toString()).update();
		return new MergeResult(survivor, merged, counts);
	}

	private OffsetDateTime now() {
		return OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
	}
}
