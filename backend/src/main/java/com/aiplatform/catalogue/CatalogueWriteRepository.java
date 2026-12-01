package com.aiplatform.catalogue;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Source-independent writes to the catalogue tables (organizations, providers, models, variants,
 * external_ids, modalities). Used by every source adapter.
 * <p>
 * Every method is idempotent: it inserts when missing and otherwise updates only columns whose
 * value actually differs ({@code IS DISTINCT FROM}), so re-running a sync with the same data changes nothing.
 */
@Repository
public class CatalogueWriteRepository {

	/** Result of an upsert: the row id, and whether it was newly created or changed. */
	public record Upserted(UUID id, boolean created, boolean changed) {
	}

	/** Which catalogue entity an external identifier points to. Exactly one per identifier (DB CHECK). */
	public enum TargetKind {
		ORGANIZATION("organization_id"), PROVIDER("provider_id"), MODEL("model_id"),
		MODEL_VARIANT("model_variant_id"), ENDPOINT("endpoint_id");

		final String column;

		TargetKind(String column) {
			this.column = column;
		}
	}

	public record Target(TargetKind kind, UUID id) {
	}

	/** Fields of a provider as reported by a source (null = not stated). */
	public record ProviderData(String slug, String displayName, String providerType, String privacyPolicyUrl,
			String termsOfServiceUrl, String statusPageUrl, String headquarters, String datacentersJson) {
	}

	/** Model fields a source states (null = not stated by this source; existing value is then kept). */
	public record ModelData(String slug, String displayName, UUID creatorOrganizationId, String modelKind,
			String description, Long contextLengthTokens, String knowledgeCutoff) {
	}

	private final JdbcClient jdbc;

	public CatalogueWriteRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	// ------------------------------------------------------------------ organizations

	public Upserted ensureOrganization(String slug) {
		String s = slug.toLowerCase(Locale.ROOT);
		Optional<UUID> existing = jdbc.sql("SELECT id FROM organizations WHERE slug = ?").param(s).query(UUID.class).optional();
		if (existing.isPresent()) {
			return new Upserted(existing.get(), false, false);
		}
		UUID id = jdbc.sql("INSERT INTO organizations (slug) VALUES (?) ON CONFLICT (slug) DO UPDATE SET slug = EXCLUDED.slug RETURNING id")
			.param(s).query(UUID.class).single();
		return new Upserted(id, true, true);
	}

	// ------------------------------------------------------------------ providers

	public Upserted upsertProvider(ProviderData p, Instant seenAt) {
		Optional<UUID> existing = jdbc.sql("SELECT id FROM providers WHERE slug = ?").param(p.slug()).query(UUID.class).optional();
		OffsetDateTime seen = utc(seenAt);
		if (existing.isEmpty()) {
			UUID id = jdbc.sql("""
					INSERT INTO providers (slug, display_name, provider_type, privacy_policy_url, terms_of_service_url,
					    status_page_url, headquarters, datacenters, listing_status, last_seen_at)
					VALUES (?, ?, ?, ?, ?, ?, ?, ?::jsonb, 'listed', ?) RETURNING id""")
				.params(p.slug(), p.displayName(), p.providerType(), p.privacyPolicyUrl(), p.termsOfServiceUrl(),
						p.statusPageUrl(), p.headquarters(), p.datacentersJson(), seen)
				.query(UUID.class).single();
			return new Upserted(id, true, true);
		}
		int changed = jdbc.sql("""
				UPDATE providers SET display_name = ?, provider_type = ?, privacy_policy_url = ?, terms_of_service_url = ?,
				    status_page_url = ?, headquarters = ?, datacenters = ?::jsonb, listing_status = 'listed'
				WHERE id = ? AND (display_name IS DISTINCT FROM ? OR provider_type IS DISTINCT FROM ?
				    OR privacy_policy_url IS DISTINCT FROM ? OR terms_of_service_url IS DISTINCT FROM ?
				    OR status_page_url IS DISTINCT FROM ? OR headquarters IS DISTINCT FROM ?
				    OR datacenters IS DISTINCT FROM ?::jsonb OR listing_status <> 'listed')""")
			.params(p.displayName(), p.providerType(), p.privacyPolicyUrl(), p.termsOfServiceUrl(), p.statusPageUrl(),
					p.headquarters(), p.datacentersJson(), existing.get(),
					p.displayName(), p.providerType(), p.privacyPolicyUrl(), p.termsOfServiceUrl(), p.statusPageUrl(),
					p.headquarters(), p.datacentersJson())
			.update();
		touchLastSeen("providers", existing.get(), seen);
		return new Upserted(existing.get(), false, changed > 0);
	}

	// ------------------------------------------------------------------ models

	/**
	 * Inserts a model by our own slug, or updates the stated fields of the existing one.
	 * Fields passed as null are left unchanged (a source not stating a value never erases another's).
	 */
	public Upserted upsertModel(ModelData m, Instant seenAt) {
		OffsetDateTime seen = utc(seenAt);
		Optional<UUID> existing = jdbc.sql("SELECT id FROM models WHERE slug = ?").param(m.slug()).query(UUID.class).optional();
		if (existing.isEmpty()) {
			UUID id = jdbc.sql("""
					INSERT INTO models (slug, display_name, creator_organization_id, model_kind, description,
					    context_length_tokens, knowledge_cutoff, listing_status, last_seen_at)
					VALUES (?, ?, ?, ?, ?, ?, ?, 'listed', ?) RETURNING id""")
				.params(m.slug(), m.displayName(), m.creatorOrganizationId(), m.modelKind(), m.description(),
						m.contextLengthTokens(), m.knowledgeCutoff(), seen)
				.query(UUID.class).single();
			return new Upserted(id, true, true);
		}
		UUID id = existing.get();
		int changed = jdbc.sql("""
				UPDATE models SET
				    display_name            = COALESCE(?, display_name),
				    creator_organization_id = COALESCE(?, creator_organization_id),
				    model_kind              = COALESCE(?, model_kind),
				    description             = COALESCE(?, description),
				    context_length_tokens   = COALESCE(?, context_length_tokens),
				    knowledge_cutoff        = COALESCE(?, knowledge_cutoff),
				    listing_status          = 'listed'
				WHERE id = ? AND (
				    display_name            IS DISTINCT FROM COALESCE(?, display_name)
				 OR creator_organization_id IS DISTINCT FROM COALESCE(?, creator_organization_id)
				 OR model_kind              IS DISTINCT FROM COALESCE(?, model_kind)
				 OR description             IS DISTINCT FROM COALESCE(?, description)
				 OR context_length_tokens   IS DISTINCT FROM COALESCE(?, context_length_tokens)
				 OR knowledge_cutoff        IS DISTINCT FROM COALESCE(?, knowledge_cutoff)
				 OR listing_status <> 'listed')""")
			.params(m.displayName(), m.creatorOrganizationId(), m.modelKind(), m.description(), m.contextLengthTokens(),
					m.knowledgeCutoff(), id,
					m.displayName(), m.creatorOrganizationId(), m.modelKind(), m.description(), m.contextLengthTokens(),
					m.knowledgeCutoff())
			.update();
		touchLastSeen("models", id, seen);
		return new Upserted(id, false, changed > 0);
	}

	/** Creates a model with a given slug (identity already decided by the caller). */
	public UUID createModel(ModelData m, Instant seenAt) {
		return jdbc.sql("""
				INSERT INTO models (slug, display_name, creator_organization_id, model_kind, description,
				    context_length_tokens, knowledge_cutoff, listing_status, last_seen_at)
				VALUES (?, ?, ?, COALESCE(?, 'model'), ?, ?, ?, 'listed', ?) RETURNING id""")
			.params(m.slug(), m.displayName(), m.creatorOrganizationId(), m.modelKind(), m.description(),
					m.contextLengthTokens(), m.knowledgeCutoff(), utc(seenAt))
			.query(UUID.class).single();
	}

	/**
	 * Updates the stated fields of an existing model (null = keep). {@code displayName} is only applied when
	 * {@code nameAuthoritative} is true (OpenRouter's name wins over a Hugging Face repo name, never the reverse).
	 */
	public boolean updateModel(UUID id, ModelData m, boolean nameAuthoritative, Instant seenAt) {
		String name = nameAuthoritative ? m.displayName() : null;
		int changed = jdbc.sql("""
				UPDATE models SET
				    display_name            = COALESCE(?, display_name),
				    creator_organization_id = COALESCE(creator_organization_id, ?),
				    model_kind              = COALESCE(?, model_kind),
				    description             = COALESCE(?, description),
				    context_length_tokens   = COALESCE(?, context_length_tokens),
				    knowledge_cutoff        = COALESCE(?, knowledge_cutoff),
				    listing_status          = 'listed'
				WHERE id = ? AND (
				    display_name            IS DISTINCT FROM COALESCE(?, display_name)
				 OR creator_organization_id IS DISTINCT FROM COALESCE(creator_organization_id, ?)
				 OR model_kind              IS DISTINCT FROM COALESCE(?, model_kind)
				 OR description             IS DISTINCT FROM COALESCE(?, description)
				 OR context_length_tokens   IS DISTINCT FROM COALESCE(?, context_length_tokens)
				 OR knowledge_cutoff        IS DISTINCT FROM COALESCE(?, knowledge_cutoff)
				 OR listing_status <> 'listed')""")
			.params(name, m.creatorOrganizationId(), m.modelKind(), m.description(), m.contextLengthTokens(),
					m.knowledgeCutoff(), id,
					name, m.creatorOrganizationId(), m.modelKind(), m.description(), m.contextLengthTokens(),
					m.knowledgeCutoff())
			.update();
		touchLastSeen("models", id, utc(seenAt));
		return changed > 0;
	}

	/** Renames a model's slug if the new slug is free. Returns true if renamed. */
	public boolean renameModelIfFree(UUID id, String newSlug) {
		return jdbc.sql("""
				UPDATE models SET slug = ? WHERE id = ? AND slug <> ?
				  AND NOT EXISTS (SELECT 1 FROM models WHERE slug = ?)""")
			.params(newSlug, id, newSlug, newSlug).update() == 1;
	}

	public String slugOf(UUID modelId) {
		return jdbc.sql("SELECT slug FROM models WHERE id = ?").param(modelId).query(String.class).single();
	}

	public boolean slugTaken(String slug) {
		return jdbc.sql("SELECT count(*) FROM models WHERE slug = ?").param(slug).query(Integer.class).single() > 0;
	}

	/** Openness observed from Hugging Face weights (never inferred from a license). Returns true if changed. */
	public boolean setOpenness(UUID modelId, String openness) {
		return jdbc.sql("UPDATE models SET openness_status = ? WHERE id = ? AND openness_status IS DISTINCT FROM ?")
			.params(openness, modelId, openness).update() > 0;
	}

	/** Hugging Face repo facts for a weights variant (all nullable = not stated). */
	public record HfVariantData(String format, Long parameterCount, String licenseValue, String licenseName,
			String licenseLink, String licenseOrigin, String gatedMode, String repoSha, String pipelineTag,
			String libraryName, String languagesJson, String tagsJson, Instant sourceCreatedAt, Instant sourceLastModifiedAt) {
	}

	/**
	 * Upserts a Hugging Face weights variant ("huggingface:<repo>") of a model.
	 * @param variantType weights_original or weights_quantized
	 */
	public Upserted upsertHfVariant(UUID modelId, String variantType, String variantKey, String displayName, HfVariantData d,
			Instant seenAt) {
		Upserted base = upsertVariant(modelId, variantType, variantKey, displayName, seenAt);
		int changed = jdbc.sql("""
				UPDATE model_variants SET model_id = ?, variant_type = ?, format = ?, parameter_count = ?,
				    parameter_count_origin = CASE WHEN ?::bigint IS NULL THEN NULL ELSE 'hf_safetensors_total' END,
				    license_value = ?, license_name = ?, license_link = ?, license_origin = ?, gated_mode = ?, repo_sha = ?,
				    pipeline_tag = ?, library_name = ?, languages = ?::jsonb, tags = ?::jsonb,
				    source_created_at = ?, source_last_modified_at = ?
				WHERE id = ? AND (model_id IS DISTINCT FROM ? OR variant_type IS DISTINCT FROM ? OR format IS DISTINCT FROM ?
				    OR parameter_count IS DISTINCT FROM ?
				    OR license_value IS DISTINCT FROM ? OR license_name IS DISTINCT FROM ? OR license_link IS DISTINCT FROM ?
				    OR license_origin IS DISTINCT FROM ? OR gated_mode IS DISTINCT FROM ? OR repo_sha IS DISTINCT FROM ?
				    OR pipeline_tag IS DISTINCT FROM ? OR library_name IS DISTINCT FROM ? OR languages IS DISTINCT FROM ?::jsonb
				    OR tags IS DISTINCT FROM ?::jsonb OR source_created_at IS DISTINCT FROM ? OR source_last_modified_at IS DISTINCT FROM ?)""")
			.params(modelId, variantType, d.format(), d.parameterCount(), d.parameterCount(), d.licenseValue(), d.licenseName(),
					d.licenseLink(), d.licenseOrigin(), d.gatedMode(), d.repoSha(), d.pipelineTag(), d.libraryName(),
					d.languagesJson(), d.tagsJson(), utc(d.sourceCreatedAt()), utc(d.sourceLastModifiedAt()), base.id(),
					modelId, variantType, d.format(), d.parameterCount(), d.licenseValue(), d.licenseName(), d.licenseLink(),
					d.licenseOrigin(), d.gatedMode(), d.repoSha(), d.pipelineTag(), d.libraryName(), d.languagesJson(),
					d.tagsJson(), utc(d.sourceCreatedAt()), utc(d.sourceLastModifiedAt()))
			.update();
		return new Upserted(base.id(), base.created(), base.changed() || changed > 0);
	}

	/** Lowercased Hugging Face repo ids attached to a model as variants. */
	public List<String> hfReposOfModel(UUID modelId) {
		return jdbc.sql("""
				SELECT substring(variant_key FROM length('huggingface:') + 1) FROM model_variants
				WHERE model_id = ? AND variant_key LIKE 'huggingface:%' ORDER BY 1""")
			.param(modelId).query(String.class).list();
	}

	/** Records "child is a <relation> of parent". Idempotent; never links a model to itself. Returns true if new. */
	public boolean ensureLineage(UUID child, UUID parent, String relation, String evidence, UUID sourceId) {
		if (child.equals(parent)) {
			return false;
		}
		return jdbc.sql("""
				INSERT INTO model_lineage (child_model_id, parent_model_id, relation, evidence, source_id)
				VALUES (?, ?, ?, ?, ?) ON CONFLICT (child_model_id, parent_model_id, relation) DO NOTHING""")
			.params(child, parent, relation, evidence, sourceId).update() == 1;
	}

	public Optional<UUID> findModelIdBySlug(String slug) {
		return jdbc.sql("SELECT COALESCE(merged_into_model_id, id) FROM models WHERE slug = ?").param(slug)
			.query(UUID.class).optional();
	}

	// ------------------------------------------------------------------ variants

	public Upserted upsertVariant(UUID modelId, String variantType, String variantKey, String displayName, Instant seenAt) {
		String key = variantKey.toLowerCase(Locale.ROOT);
		OffsetDateTime seen = utc(seenAt);
		Optional<UUID> existing = jdbc.sql("SELECT id FROM model_variants WHERE variant_key = ?").param(key).query(UUID.class).optional();
		if (existing.isEmpty()) {
			UUID id = jdbc.sql("""
					INSERT INTO model_variants (model_id, variant_type, variant_key, display_name, listing_status, last_seen_at)
					VALUES (?, ?, ?, ?, 'listed', ?) RETURNING id""")
				.params(modelId, variantType, key, displayName, seen).query(UUID.class).single();
			return new Upserted(id, true, true);
		}
		int changed = jdbc.sql("""
				UPDATE model_variants SET display_name = ?, listing_status = 'listed'
				WHERE id = ? AND (display_name IS DISTINCT FROM ? OR listing_status <> 'listed')""")
			.params(displayName, existing.get(), displayName).update();
		touchLastSeen("model_variants", existing.get(), seen);
		return new Upserted(existing.get(), false, changed > 0);
	}

	/**
	 * Marks variants whose key starts with {@code keyPrefix} and that were not seen in this run as 'not_seen',
	 * then marks models 'not_seen' when ALL their variants are not seen. Nothing is deleted.
	 * @return number of variants newly marked not_seen
	 */
	public int markUnseenVariants(String keyPrefix, Collection<UUID> seenVariantIds) {
		UUID[] seen = seenVariantIds.toArray(UUID[]::new);
		int n = jdbc.sql("""
				UPDATE model_variants SET listing_status = 'not_seen'
				WHERE variant_key LIKE ? AND listing_status = 'listed' AND NOT (id = ANY (?))""")
			.params(keyPrefix + "%", seen).update();
		jdbc.sql("""
				UPDATE models m SET listing_status = 'not_seen'
				WHERE m.listing_status = 'listed'
				  AND EXISTS (SELECT 1 FROM model_variants v WHERE v.model_id = m.id)
				  AND NOT EXISTS (SELECT 1 FROM model_variants v WHERE v.model_id = m.id AND v.listing_status = 'listed')""")
			.update();
		return n;
	}

	public int markUnseenProviders(Collection<UUID> seenProviderIds) {
		return jdbc.sql("UPDATE providers SET listing_status = 'not_seen' WHERE listing_status = 'listed' AND NOT (id = ANY (?))")
			.param(seenProviderIds.toArray(UUID[]::new)).update();
	}

	// ------------------------------------------------------------------ endpoints

	/** Endpoint fields as stated by the access source (null = not stated). */
	public record EndpointData(UUID modelId, UUID providerId, UUID accessSourceId, String externalModelId,
			String externalTag, String offeringVariant, String providerNameRaw, String displayName, String quantization,
			Long contextLengthTokens, Long maxPromptTokens, Long maxCompletionTokens, String supportedParametersJson,
			Integer statusRaw) {
	}

	public Upserted upsertEndpoint(EndpointData e, Instant seenAt) {
		OffsetDateTime seen = utc(seenAt);
		Optional<UUID> existing = jdbc.sql("""
				SELECT id FROM endpoints WHERE access_source_id = ? AND external_model_id = ? AND external_tag = ?""")
			.params(e.accessSourceId(), e.externalModelId(), e.externalTag()).query(UUID.class).optional();
		if (existing.isEmpty()) {
			UUID id = jdbc.sql("""
					INSERT INTO endpoints (model_id, provider_id, access_source_id, external_model_id, external_tag,
					    offering_variant, provider_name_raw, display_name, quantization, context_length_tokens,
					    max_prompt_tokens, max_completion_tokens, supported_parameters, status_raw, listing_status, last_seen_at)
					VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?, 'listed', ?) RETURNING id""")
				.params(e.modelId(), e.providerId(), e.accessSourceId(), e.externalModelId(), e.externalTag(),
						e.offeringVariant(), e.providerNameRaw(), e.displayName(), e.quantization(), e.contextLengthTokens(),
						e.maxPromptTokens(), e.maxCompletionTokens(), e.supportedParametersJson(), e.statusRaw(), seen)
				.query(UUID.class).single();
			return new Upserted(id, true, true);
		}
		int changed = jdbc.sql("""
				UPDATE endpoints SET model_id = ?, provider_id = ?, offering_variant = ?, provider_name_raw = ?,
				    display_name = ?, quantization = ?, context_length_tokens = ?, max_prompt_tokens = ?,
				    max_completion_tokens = ?, supported_parameters = ?::jsonb, status_raw = ?, listing_status = 'listed'
				WHERE id = ? AND (model_id IS DISTINCT FROM ? OR provider_id IS DISTINCT FROM ?
				    OR offering_variant IS DISTINCT FROM ? OR provider_name_raw IS DISTINCT FROM ?
				    OR display_name IS DISTINCT FROM ? OR quantization IS DISTINCT FROM ?
				    OR context_length_tokens IS DISTINCT FROM ? OR max_prompt_tokens IS DISTINCT FROM ?
				    OR max_completion_tokens IS DISTINCT FROM ? OR supported_parameters IS DISTINCT FROM ?::jsonb
				    OR status_raw IS DISTINCT FROM ? OR listing_status <> 'listed')""")
			.params(e.modelId(), e.providerId(), e.offeringVariant(), e.providerNameRaw(), e.displayName(),
					e.quantization(), e.contextLengthTokens(), e.maxPromptTokens(), e.maxCompletionTokens(),
					e.supportedParametersJson(), e.statusRaw(), existing.get(),
					e.modelId(), e.providerId(), e.offeringVariant(), e.providerNameRaw(), e.displayName(),
					e.quantization(), e.contextLengthTokens(), e.maxPromptTokens(), e.maxCompletionTokens(),
					e.supportedParametersJson(), e.statusRaw())
			.update();
		touchLastSeen("endpoints", existing.get(), seen);
		return new Upserted(existing.get(), false, changed > 0);
	}

	/** The model an existing endpoint belongs to, if the endpoint exists. */
	public Optional<UUID> findEndpointModel(UUID accessSourceId, String externalModelId, String externalTag) {
		return jdbc.sql("SELECT model_id FROM endpoints WHERE access_source_id = ? AND external_model_id = ? AND external_tag = ?")
			.params(accessSourceId, externalModelId, externalTag).query(UUID.class).optional();
	}

	public Optional<UUID> findEndpointId(UUID accessSourceId, String externalModelId, String externalTag) {
		return jdbc.sql("SELECT id FROM endpoints WHERE access_source_id = ? AND external_model_id = ? AND external_tag = ?")
			.params(accessSourceId, externalModelId, externalTag).query(UUID.class).optional();
	}

	/** Endpoints of this model and access source that were not in the latest list become 'not_seen'. */
	public int markUnseenEndpoints(UUID modelId, UUID accessSourceId, Collection<UUID> seenEndpointIds) {
		return jdbc.sql("""
				UPDATE endpoints SET listing_status = 'not_seen'
				WHERE model_id = ? AND access_source_id = ? AND listing_status = 'listed' AND NOT (id = ANY (?))""")
			.params(modelId, accessSourceId, seenEndpointIds.toArray(UUID[]::new)).update();
	}

	// ------------------------------------------------------------------ external ids

	/** Result of {@link #ensureExternalId}: {@code conflict} = the id already points to a DIFFERENT entity. */
	public record ExternalIdLink(UUID id, Target target, boolean created, boolean conflict) {
	}

	/**
	 * Records that {@code sourceId} uses {@code externalId} for {@code target}. If the identifier already exists it is
	 * never silently re-pointed: the existing link is kept and {@code conflict} is reported (P-12: no silent merges).
	 */
	public ExternalIdLink ensureExternalId(UUID sourceId, String idType, String externalId, Target target,
			String matchMethod, Instant seenAt) {
		String normalized = externalId.strip().toLowerCase(Locale.ROOT);
		OffsetDateTime seen = utc(seenAt);
		Optional<ExternalIdLink> existing = findExternalId(sourceId, idType, normalized);
		if (existing.isPresent()) {
			jdbc.sql("UPDATE external_ids SET last_seen_at = ? WHERE id = ?").params(seen, existing.get().id()).update();
			boolean conflict = !existing.get().target().equals(target);
			return new ExternalIdLink(existing.get().id(), existing.get().target(), false, conflict);
		}
		UUID id = jdbc.sql("INSERT INTO external_ids (source_id, id_type, external_id, external_id_normalized, "
				+ target.kind().column + ", match_method, first_seen_at, last_seen_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?) RETURNING id")
			.params(sourceId, idType, externalId.strip(), normalized, target.id(), matchMethod, seen, seen)
			.query(UUID.class).single();
		return new ExternalIdLink(id, target, true, false);
	}

	public Optional<ExternalIdLink> findExternalId(UUID sourceId, String idType, String externalId) {
		String normalized = externalId.strip().toLowerCase(Locale.ROOT);
		return jdbc.sql("""
				SELECT id, organization_id, provider_id, model_id, model_variant_id, endpoint_id
				FROM external_ids WHERE source_id = ? AND id_type = ? AND external_id_normalized = ?""")
			.params(sourceId, idType, normalized)
			.query((rs, n) -> {
				Target t = null;
				for (TargetKind k : TargetKind.values()) {
					UUID v = rs.getObject(k.column, UUID.class);
					if (v != null) {
						t = new Target(k, v);
					}
				}
				return new ExternalIdLink(rs.getObject("id", UUID.class), t, false, false);
			})
			.optional();
	}

	// ------------------------------------------------------------------ modalities

	/** One modality word as stated by a source. */
	public record ModalityRow(String direction, String modality, String rawValue) {
	}

	/**
	 * Replaces this model's modalities from ONE origin (e.g. 'openrouter_architecture') with the given set.
	 * Returns true if anything changed. Rows from other origins are untouched.
	 * Returns the rows that could not be stored because they collided on the primary key (should not happen).
	 */
	public ModalityResult replaceModalities(UUID modelId, String derivedFrom, List<ModalityRow> rows) {
		List<String> before = jdbc.sql("""
				SELECT direction || ':' || modality || ':' || raw_value FROM model_modalities
				WHERE model_id = ? AND derived_from = ? ORDER BY 1""")
			.params(modelId, derivedFrom).query(String.class).list();
		jdbc.sql("DELETE FROM model_modalities WHERE model_id = ? AND derived_from = ?").params(modelId, derivedFrom).update();
		List<ModalityRow> collisions = new java.util.ArrayList<>();
		for (ModalityRow r : rows) {
			int inserted = jdbc.sql("""
					INSERT INTO model_modalities (model_id, direction, modality, derived_from, raw_value)
					VALUES (?, ?, ?, ?, ?) ON CONFLICT DO NOTHING""")
				.params(modelId, r.direction(), r.modality(), derivedFrom, r.rawValue()).update();
			if (inserted == 0) {
				collisions.add(r);
			}
		}
		List<String> after = jdbc.sql("""
				SELECT direction || ':' || modality || ':' || raw_value FROM model_modalities
				WHERE model_id = ? AND derived_from = ? ORDER BY 1""")
			.params(modelId, derivedFrom).query(String.class).list();
		return new ModalityResult(!before.equals(after), collisions);
	}

	public record ModalityResult(boolean changed, List<ModalityRow> collisions) {
	}

	// ------------------------------------------------------------------ helpers

	private void touchLastSeen(String table, UUID id, OffsetDateTime seen) {
		// last_seen_at alone is bookkeeping, not a content change; it does not bump updated_at semantics we report.
		jdbc.sql("UPDATE " + table + " SET last_seen_at = ? WHERE id = ? AND last_seen_at IS DISTINCT FROM ?")
			.params(seen, id, seen).update();
	}

	private static OffsetDateTime utc(Instant t) {
		return t == null ? null : OffsetDateTime.ofInstant(t, ZoneOffset.UTC);
	}
}
