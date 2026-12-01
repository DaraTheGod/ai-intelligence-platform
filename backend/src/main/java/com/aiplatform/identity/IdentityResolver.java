package com.aiplatform.identity;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Decides which catalogue model a source record belongs to, following the owner-approved rules
 * (P-12, DECISIONS #30). The SAME final grouping results whichever source is synced first.
 * <ol>
 *   <li><b>Already linked:</b> the source's own identifier is known → that model.</li>
 *   <li><b>Explicit reference:</b> OpenRouter's {@code hugging_face_id} names a Hugging Face repo → same model.</li>
 *   <li><b>Exact slug:</b> same lowercase "namespace/name" → same model, ONLY if nothing conflicts:
 *       the model must not already carry a different Hugging Face repo, and OpenRouter must not name a
 *       different repo for it. A conflict → a separate model plus an identity review candidate.</li>
 *   <li>Otherwise a new model. Similar names are never merged here (see {@link CandidateService}).</li>
 * </ol>
 * Each decision is returned with the match method stored on the external identifier, so it stays auditable.
 */
@Component
public class IdentityResolver {

	/**
	 * @param modelId       existing model to use, or null → create a new model with {@code newSlug}
	 * @param matchMethod   source_native | explicit_reference | exact_slug
	 * @param newSlug       slug for a new model (may carry a "~or"/"~hf" suffix when the plain slug is taken by a conflicting model)
	 * @param preferredSlug when OpenRouter attaches to a model created from Hugging Face, OpenRouter's slug is preferred
	 *                      (so the final slug does not depend on sync order); applied only if free
	 * @param conflictsWith models that must become review candidates with the resulting model
	 * @param conflictReason candidate reason when {@code conflictsWith} is not empty
	 */
	public record Resolution(UUID modelId, String matchMethod, String newSlug, String preferredSlug,
			List<UUID> conflictsWith, String conflictReason) {

		static Resolution existing(UUID id, String method) {
			return new Resolution(id, method, null, null, List.of(), null);
		}
	}

	private final JdbcClient jdbc;

	public IdentityResolver(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	// ------------------------------------------------------------------ OpenRouter

	/**
	 * @param rawOpenRouterId  e.g. "liquid/lfm-3-1.7b" (or an offering id)
	 * @param baseSlug         our slug from the id, e.g. "liquid/lfm-3-1.7b"
	 * @param hfRepoClaim      OpenRouter's hugging_face_id (null if not stated)
	 */
	public Resolution forOpenRouter(UUID openRouterSourceId, UUID huggingFaceSourceId, String rawOpenRouterId,
			String baseSlug, String hfRepoClaim) {
		Optional<UUID> linked = modelOfExternalId(openRouterSourceId, "openrouter_model_id", rawOpenRouterId);
		if (linked.isPresent()) {
			return Resolution.existing(linked.get(), "source_native");
		}
		if (hfRepoClaim != null) {
			Optional<UUID> viaRepo = modelOfExternalId(huggingFaceSourceId, "hf_repo_id", hfRepoClaim);
			if (viaRepo.isPresent()) {
				return new Resolution(viaRepo.get(), "explicit_reference", null, baseSlug, List.of(), null);
			}
		}
		Optional<UUID> bySlug = modelBySlug(baseSlug);
		if (bySlug.isEmpty()) {
			return new Resolution(null, "source_native", baseSlug, null, List.of(), null);
		}
		UUID candidate = bySlug.get();
		List<String> repos = hfReposOf(candidate);
		boolean conflict = hfRepoClaim != null && !repos.isEmpty() && !repos.contains(lower(hfRepoClaim));
		if (conflict) {
			return new Resolution(null, "source_native", freeSlug(baseSlug + "~or"), null, List.of(candidate),
					"exact_slug_with_conflict");
		}
		return Resolution.existing(candidate, "exact_slug");
	}

	// ------------------------------------------------------------------ Hugging Face

	public Resolution forHuggingFace(UUID huggingFaceSourceId, UUID openRouterSourceId, String repoId) {
		return forHuggingFace(huggingFaceSourceId, openRouterSourceId, repoId, List.of());
	}

	/**
	 * @param alsoKnownAs earlier names of the same repo. Hugging Face redirects renamed repos (e.g. an old
	 *                    "CohereForAI/x" answers as "CohereLabs/x") while OpenRouter may still name the old id;
	 *                    links and explicit references through either name count.
	 */
	public Resolution forHuggingFace(UUID huggingFaceSourceId, UUID openRouterSourceId, String repoId, List<String> alsoKnownAs) {
		List<String> names = new java.util.ArrayList<>();
		names.add(repoId);
		names.addAll(alsoKnownAs);
		for (String name : names) {
			Optional<UUID> linked = modelOfExternalId(huggingFaceSourceId, "hf_repo_id", name);
			if (linked.isPresent()) {
				return Resolution.existing(linked.get(), "source_native");
			}
		}
		List<UUID> claimants = new java.util.ArrayList<>();
		for (String name : names) {
			for (UUID id : modelsClaimingRepo(openRouterSourceId, name)) {
				if (!claimants.contains(id)) {
					claimants.add(id);
				}
			}
		}
		if (claimants.size() == 1) {
			return Resolution.existing(claimants.get(0), "explicit_reference");
		}
		String slug = lower(repoId);
		if (claimants.size() > 1) {
			// Two OpenRouter models name the same repo: link to neither; let the owner decide.
			// "~hf" marks it as the Hugging Face side of an unresolved conflict (a plain numeric suffix could look like a version).
			return new Resolution(null, "source_native", freeSlug(slug + "~hf"), null, claimants, "conflicting_explicit_reference");
		}
		Optional<UUID> bySlug = modelBySlug(slug);
		if (bySlug.isEmpty()) {
			return new Resolution(null, "source_native", slug, null, List.of(), null);
		}
		UUID candidate = bySlug.get();
		Optional<String> namedRepo = hfRepoClaimOf(openRouterSourceId, candidate);
		List<String> repos = hfReposOf(candidate);
		List<String> allNames = names.stream().map(IdentityResolver::lower).toList();
		boolean conflict = (namedRepo.isPresent() && !allNames.contains(namedRepo.get()))
				|| (!repos.isEmpty() && repos.stream().noneMatch(allNames::contains));
		if (conflict) {
			return new Resolution(null, "source_native", freeSlug(slug + "~hf"), null, List.of(candidate),
					"exact_slug_with_conflict");
		}
		return Resolution.existing(candidate, "exact_slug");
	}

	/** Model of a Hugging Face repo or of an OpenRouter-slug-named model (used for lineage parents). */
	public Optional<UUID> modelForRepoReference(UUID huggingFaceSourceId, String repoId) {
		return modelOfExternalId(huggingFaceSourceId, "hf_repo_id", repoId).or(() -> modelBySlug(lower(repoId)));
	}

	// ------------------------------------------------------------------ queries

	/** Model behind an external identifier (directly, or through a variant), following merges. */
	public Optional<UUID> modelOfExternalId(UUID sourceId, String idType, String externalId) {
		return jdbc.sql("""
				SELECT COALESCE(m.merged_into_model_id, m.id)
				FROM external_ids x
				LEFT JOIN model_variants v ON v.id = x.model_variant_id
				JOIN models m ON m.id = COALESCE(x.model_id, v.model_id)
				WHERE x.source_id = ? AND x.id_type = ? AND x.external_id_normalized = ?""")
			.params(sourceId, idType, lower(externalId)).query(UUID.class).optional();
	}

	Optional<UUID> modelBySlug(String slug) {
		return jdbc.sql("SELECT COALESCE(merged_into_model_id, id) FROM models WHERE slug = ?").param(slug)
			.query(UUID.class).optional();
	}

	/** Models whose CURRENT OpenRouter claim hugging_face_id equals the repo (case-insensitive). */
	List<UUID> modelsClaimingRepo(UUID openRouterSourceId, String repoId) {
		return jdbc.sql("""
				SELECT DISTINCT COALESCE(m.merged_into_model_id, m.id) AS id, min(m.slug) AS s
				FROM field_claims c JOIN models m ON m.id = c.model_id
				WHERE c.source_id = ? AND c.field_key = 'hugging_face_id' AND c.superseded_at IS NULL
				  AND lower(c.value #>> '{}') = ?
				GROUP BY 1 ORDER BY s""")
			.params(openRouterSourceId, lower(repoId)).query((rs, n) -> rs.getObject("id", UUID.class)).list();
	}

	Optional<String> hfRepoClaimOf(UUID openRouterSourceId, UUID modelId) {
		return jdbc.sql("""
				SELECT lower(value #>> '{}') FROM field_claims
				WHERE source_id = ? AND model_id = ? AND field_key = 'hugging_face_id' AND superseded_at IS NULL
				LIMIT 1""")
			.params(openRouterSourceId, modelId).query(String.class).optional();
	}

	List<String> hfReposOf(UUID modelId) {
		return jdbc.sql("""
				SELECT substring(variant_key FROM length('huggingface:') + 1) FROM model_variants
				WHERE model_id = ? AND variant_key LIKE 'huggingface:%'""")
			.param(modelId).query(String.class).list();
	}

	private String freeSlug(String slug) {
		String s = slug;
		for (int i = 2; modelBySlug(s).isPresent(); i++) {
			s = slug + i;
		}
		return s;
	}

	static String lower(String s) {
		return s.strip().toLowerCase(Locale.ROOT);
	}
}
