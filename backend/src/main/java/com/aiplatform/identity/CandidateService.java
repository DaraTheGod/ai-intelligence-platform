package com.aiplatform.identity;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * Identity review candidates: "these two models MAY be the same". Nothing is merged here; the owner decides
 * ({@link ModelMergeService}). Rejected pairs are remembered and never suggested again (database UNIQUE pair).
 */
@Service
public class CandidateService {

	/** Remainder that only looks like a version label, e.g. "v03", "2507", "0425". */
	static final Pattern VERSION_SUFFIX = Pattern.compile("^v?\\d+$");

	private final JdbcClient jdbc;

	public CandidateService(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** Records a pending candidate (idempotent; ignored if the pair already exists or either model was merged). */
	public boolean suggest(UUID a, UUID b, String reason, String evidenceJson) {
		if (a.equals(b)) {
			return false;
		}
		return jdbc.sql("""
				INSERT INTO identity_match_candidates (model_a_id, model_b_id, reason, evidence)
				SELECT LEAST(?::uuid, ?::uuid), GREATEST(?::uuid, ?::uuid), ?, ?::jsonb
				WHERE NOT EXISTS (SELECT 1 FROM models WHERE id IN (?, ?) AND merged_into_model_id IS NOT NULL)
				ON CONFLICT (model_a_id, model_b_id) DO NOTHING""")
			.params(a, b, a, b, reason, evidenceJson, a, b).update() == 1;
	}

	/**
	 * Rule 4 of P-12: same creator organization, one model known only from OpenRouter and the other only from
	 * Hugging Face, and names equal after normalizing, or differing only by a version label
	 * (e.g. "mistral-7b-instruct" vs "Mistral-7B-Instruct-v0.3"). Produces SUGGESTIONS only.
	 * @return number of new candidates
	 */
	public int detectSimilarNames() {
		record Row(UUID id, UUID org, String name, boolean openRouter, boolean huggingFace) {
		}
		List<Row> rows = jdbc.sql("""
				SELECT m.id, m.creator_organization_id AS org, split_part(m.slug, '/', 2) AS name,
				       EXISTS (SELECT 1 FROM model_variants v WHERE v.model_id = m.id AND v.variant_key LIKE 'openrouter:%') AS o,
				       EXISTS (SELECT 1 FROM model_variants v WHERE v.model_id = m.id AND v.variant_key LIKE 'huggingface:%') AS h
				FROM models m
				WHERE m.merged_into_model_id IS NULL AND m.creator_organization_id IS NOT NULL""")
			.query((rs, n) -> new Row(rs.getObject("id", UUID.class), rs.getObject("org", UUID.class),
					rs.getString("name"), rs.getBoolean("o"), rs.getBoolean("h")))
			.list();
		Map<UUID, List<Row>> byOrg = rows.stream().collect(Collectors.groupingBy(Row::org));
		int created = 0;
		for (List<Row> group : byOrg.values()) {
			List<Row> orOnly = new ArrayList<>();
			List<Row> hfOnly = new ArrayList<>();
			for (Row r : group) {
				if (r.openRouter() && !r.huggingFace()) {
					orOnly.add(r);
				}
				else if (r.huggingFace() && !r.openRouter()) {
					hfOnly.add(r);
				}
			}
			for (Row o : orOnly) {
				for (Row h : hfOnly) {
					if (similar(o.name(), h.name())) {
						created += suggest(o.id(), h.id(), "similar_name_same_creator",
								"{\"rule\":\"normalized names equal or differ only by a version label\",\"openrouter_name\":\""
										+ esc(o.name()) + "\",\"huggingface_name\":\"" + esc(h.name()) + "\"}") ? 1 : 0;
					}
				}
			}
		}
		return created;
	}

	static boolean similar(String a, String b) {
		String x = normalize(a);
		String y = normalize(b);
		if (x.isEmpty() || y.isEmpty()) {
			return false;
		}
		if (x.equals(y)) {
			return true;
		}
		String shorter = x.length() < y.length() ? x : y;
		String longer = x.length() < y.length() ? y : x;
		return longer.startsWith(shorter) && VERSION_SUFFIX.matcher(longer.substring(shorter.length())).matches();
	}

	static String normalize(String s) {
		return s == null ? "" : s.toLowerCase(Locale.ROOT).replaceAll("~(or|hf)\\d*$", "").replaceAll("[^a-z0-9]", "");
	}

	private static String esc(String s) {
		return s.replace("\\", "\\\\").replace("\"", "\\\"");
	}
}
