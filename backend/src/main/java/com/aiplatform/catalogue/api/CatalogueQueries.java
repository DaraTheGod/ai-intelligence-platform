package com.aiplatform.catalogue.api;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.aiplatform.common.api.ApiErrors.BadRequestException;
import com.aiplatform.common.api.PageResponse;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Read-only catalogue queries for the API (slice 9). Unknown values are returned as null (never 0 or "").
 * Prices are returned as exact decimal TEXT (plus the source's original text) so no client rounds them.
 */
@Repository
public class CatalogueQueries {

	// ------------------------------------------------------------------ response shapes

	public record ModelSummary(UUID id, String slug, String displayName, String creator, String modelKind,
			Long contextLengthTokens, String opennessStatus, String listingStatus, int listedEndpoints,
			List<String> inputModalities, List<String> outputModalities, List<String> sources, OffsetDateTime updatedAt) {
	}

	public record ExternalId(String source, String idType, String externalId, String matchMethod, String pointsTo) {
	}

	public record SourceAttribution(String source, String attribution, OffsetDateTime lastRetrievedAt) {
	}

	public record ModelDetail(ModelSummary model, String description, String knowledgeCutoff, String releaseDate,
			List<ExternalId> externalIds, List<SourceAttribution> attribution) {
	}

	public record Variant(UUID id, String variantType, String variantKey, String displayName, String format,
			String quantization, Long parameterCount, String parameterCountOrigin, String license, String licenseName,
			String licenseLink, String licenseOrigin, String gatedMode, String pipelineTag, JsonNode languages,
			String listingStatus) {
	}

	public record LineageLink(String relation, String direction, UUID modelId, String slug, String evidence) {
	}

	public record Price(String component, String componentRaw, String unit, String currency, String amount, String rawValue,
			boolean variable, Long tierMinPromptTokens, JsonNode tierConditions, OffsetDateTime validFrom, OffsetDateTime validTo) {
	}

	public record Endpoint(UUID id, UUID modelId, String modelSlug, UUID providerId, String providerSlug,
			String providerNameRaw, String externalModelId, String externalTag, String quantization,
			Long contextLengthTokens, Long maxPromptTokens, Long maxCompletionTokens, JsonNode supportedParameters,
			Integer statusRaw, String listingStatus, OffsetDateTime lastSeenAt, List<Price> currentPrices) {
	}

	public record Claim(String source, String field, JsonNode value, String sourcePath, OffsetDateTime observedAt,
			OffsetDateTime supersededAt) {
	}

	public record Provenance(List<Claim> current, List<Claim> history, List<JsonNode> conflicts) {
	}

	public record Organization(UUID id, String slug, String displayName, int models) {
	}

	public record Provider(UUID id, String slug, String displayName, String providerType, String headquarters,
			JsonNode datacenters, String privacyPolicyUrl, String termsOfServiceUrl, String statusPageUrl,
			String listingStatus, int listedEndpoints) {
	}

	public record Source(String key, String displayName, String sourceType, String reuseStatus, boolean syncEnabled,
			String attribution, String termsUrl, OffsetDateTime lastSuccessfulSync) {
	}

	/** Filters for GET /models. Null = no filter. */
	public record ModelFilter(String q, String creator, String provider, String inputModality, String outputModality,
			Long minContext, String openness, Boolean hasEndpoints, String kind, boolean includeNotSeen, String source,
			String sort) {
	}

	static final Map<String, String> SORTS = Map.of(
			"name", "lower(m.display_name), m.slug",
			"updated", "m.updated_at DESC, m.slug",
			"context", "m.context_length_tokens DESC NULLS LAST, m.slug");
	static final Set<String> MODALITIES = Set.of("text", "image", "audio", "video", "file", "embeddings", "other");
	static final Set<String> OPENNESS = Set.of("unknown", "open_weights", "open_weights_gated", "api_only_observed");

	private final JdbcClient jdbc;
	private final JsonMapper mapper;

	public CatalogueQueries(JdbcClient jdbc, JsonMapper mapper) {
		this.jdbc = jdbc;
		this.mapper = mapper;
	}

	// ------------------------------------------------------------------ models

	private static final String SUMMARY_SELECT = """
			SELECT m.id, m.slug, m.display_name, o.slug AS creator, m.model_kind, m.context_length_tokens, m.openness_status,
			       m.listing_status, m.updated_at,
			       (SELECT count(*) FROM endpoints e WHERE e.model_id = m.id AND e.listing_status = 'listed') AS listed_endpoints,
			       ARRAY(SELECT DISTINCT mm.modality FROM model_modalities mm WHERE mm.model_id = m.id AND mm.direction = 'input' ORDER BY 1) AS inputs,
			       ARRAY(SELECT DISTINCT mm.modality FROM model_modalities mm WHERE mm.model_id = m.id AND mm.direction = 'output' ORDER BY 1) AS outputs,
			       ARRAY(SELECT DISTINCT split_part(v.variant_key, ':', 1) FROM model_variants v WHERE v.model_id = m.id ORDER BY 1) AS sources
			FROM models m LEFT JOIN organizations o ON o.id = m.creator_organization_id
			""";

	public PageResponse<ModelSummary> listModels(ModelFilter f, int page, int size) {
		PageResponse.check(page, size);
		String order = SORTS.get(f.sort() == null ? "name" : f.sort());
		if (order == null) {
			throw new BadRequestException("sort must be one of " + SORTS.keySet());
		}
		check(f.inputModality(), MODALITIES, "inputModality");
		check(f.outputModality(), MODALITIES, "outputModality");
		check(f.openness(), OPENNESS, "openness");
		check(f.kind(), Set.of("model", "router"), "kind");
		check(f.source(), Set.of("openrouter", "huggingface"), "source");

		List<String> where = new ArrayList<>(List.of("m.merged_into_model_id IS NULL"));
		List<Object> params = new ArrayList<>();
		if (!f.includeNotSeen()) {
			where.add("m.listing_status = 'listed'");
		}
		if (f.q() != null && !f.q().isBlank()) {
			where.add("(lower(m.display_name) LIKE ? OR m.slug LIKE ?)");
			String like = "%" + f.q().strip().toLowerCase().replace("%", "\\%").replace("_", "\\_") + "%";
			params.add(like);
			params.add(like);
		}
		if (f.creator() != null) {
			where.add("o.slug = ?");
			params.add(f.creator().toLowerCase());
		}
		if (f.provider() != null) {
			where.add("EXISTS (SELECT 1 FROM endpoints e JOIN providers p ON p.id = e.provider_id WHERE e.model_id = m.id AND p.slug = ? AND e.listing_status = 'listed')");
			params.add(f.provider().toLowerCase());
		}
		if (f.inputModality() != null) {
			where.add("EXISTS (SELECT 1 FROM model_modalities mm WHERE mm.model_id = m.id AND mm.direction = 'input' AND mm.modality = ?)");
			params.add(f.inputModality());
		}
		if (f.outputModality() != null) {
			where.add("EXISTS (SELECT 1 FROM model_modalities mm WHERE mm.model_id = m.id AND mm.direction = 'output' AND mm.modality = ?)");
			params.add(f.outputModality());
		}
		if (f.minContext() != null) {
			where.add("m.context_length_tokens >= ?");
			params.add(f.minContext());
		}
		if (f.openness() != null) {
			where.add("m.openness_status = ?");
			params.add(f.openness());
		}
		if (f.hasEndpoints() != null) {
			where.add((f.hasEndpoints() ? "" : "NOT ") + "EXISTS (SELECT 1 FROM endpoints e WHERE e.model_id = m.id AND e.listing_status = 'listed')");
		}
		if (f.kind() != null) {
			where.add("m.model_kind = ?");
			params.add(f.kind());
		}
		else {
			where.add("m.model_kind = 'model'");   // routers are excluded unless asked for (PHASE_1_PLAN §6.3)
		}
		if (f.source() != null) {
			where.add("EXISTS (SELECT 1 FROM model_variants v WHERE v.model_id = m.id AND v.variant_key LIKE ?)");
			params.add(f.source() + ":%");
		}
		String whereSql = " WHERE " + String.join(" AND ", where);
		long total = jdbc.sql("SELECT count(*) FROM models m LEFT JOIN organizations o ON o.id = m.creator_organization_id" + whereSql)
			.params(params).query(Long.class).single();
		List<Object> pageParams = new ArrayList<>(params);
		pageParams.add(size);
		pageParams.add((long) page * size);
		List<ModelSummary> items = jdbc.sql(SUMMARY_SELECT + whereSql + " ORDER BY " + order + " LIMIT ? OFFSET ?")
			.params(pageParams).query((rs, n) -> summary(rs)).list();
		return PageResponse.of(items, page, size, total);
	}

	/** The model's own row (may be merged: callers check {@link #mergedInto}). */
	public Optional<ModelSummary> model(UUID id) {
		return jdbc.sql(SUMMARY_SELECT + " WHERE m.id = ?").param(id).query((rs, n) -> summary(rs)).optional();
	}

	public Optional<UUID> mergedInto(UUID id) {
		return jdbc.sql("SELECT merged_into_model_id FROM models WHERE id = ? AND merged_into_model_id IS NOT NULL")
			.param(id).query(UUID.class).optional();
	}

	public ModelDetail modelDetail(ModelSummary s) {
		Map<String, Object> row = jdbc.sql("SELECT description, knowledge_cutoff, release_date::text AS release_date FROM models WHERE id = ?")
			.param(s.id()).query().singleRow();
		List<ExternalId> ids = jdbc.sql("""
				SELECT src.source_key, x.id_type, x.external_id, x.match_method,
				       CASE WHEN x.model_id IS NOT NULL THEN 'model' ELSE 'variant' END AS points_to
				FROM external_ids x JOIN sources src ON src.id = x.source_id
				LEFT JOIN model_variants v ON v.id = x.model_variant_id
				WHERE COALESCE(x.model_id, v.model_id) = ? ORDER BY 1, 2, 3""")
			.param(s.id())
			.query((rs, n) -> new ExternalId(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5)))
			.list();
		List<SourceAttribution> attribution = jdbc.sql("""
				SELECT src.source_key, src.attribution_text, max(sr.retrieved_at) AS last
				FROM external_ids x JOIN sources src ON src.id = x.source_id
				LEFT JOIN model_variants v ON v.id = x.model_variant_id
				JOIN source_records sr ON sr.external_ref_id = x.id
				WHERE COALESCE(x.model_id, v.model_id) = ? GROUP BY 1, 2 ORDER BY 1""")
			.param(s.id())
			.query((rs, n) -> new SourceAttribution(rs.getString(1), rs.getString(2), rs.getObject(3, OffsetDateTime.class)))
			.list();
		return new ModelDetail(s, (String) row.get("description"), (String) row.get("knowledge_cutoff"),
				(String) row.get("release_date"), ids, attribution);
	}

	public List<Variant> variants(UUID modelId) {
		return jdbc.sql("""
				SELECT id, variant_type, variant_key, display_name, format, quantization, parameter_count, parameter_count_origin,
				       license_value, license_name, license_link, license_origin, gated_mode, pipeline_tag, languages::text AS languages,
				       listing_status
				FROM model_variants WHERE model_id = ? ORDER BY variant_key""")
			.param(modelId)
			.query((rs, n) -> new Variant(rs.getObject("id", UUID.class), rs.getString("variant_type"), rs.getString("variant_key"),
					rs.getString("display_name"), rs.getString("format"), rs.getString("quantization"),
					(Long) rs.getObject("parameter_count"), rs.getString("parameter_count_origin"), rs.getString("license_value"),
					rs.getString("license_name"), rs.getString("license_link"), rs.getString("license_origin"),
					rs.getString("gated_mode"), rs.getString("pipeline_tag"), json(rs.getString("languages")), rs.getString("listing_status")))
			.list();
	}

	public List<LineageLink> lineage(UUID modelId) {
		return jdbc.sql("""
				SELECT l.relation, 'parent' AS direction, p.id, p.slug, l.evidence FROM model_lineage l JOIN models p ON p.id = l.parent_model_id WHERE l.child_model_id = ?
				UNION ALL
				SELECT l.relation, 'child', c.id, c.slug, l.evidence FROM model_lineage l JOIN models c ON c.id = l.child_model_id WHERE l.parent_model_id = ?
				ORDER BY 2, 4""")
			.params(modelId, modelId)
			.query((rs, n) -> new LineageLink(rs.getString(1), rs.getString(2), rs.getObject(3, UUID.class), rs.getString(4), rs.getString(5)))
			.list();
	}

	public Provenance provenance(UUID modelId) {
		String sql = """
				SELECT src.source_key, c.field_key, c.value::text AS v, c.source_path, c.observed_at, c.superseded_at
				FROM field_claims c JOIN sources src ON src.id = c.source_id
				LEFT JOIN model_variants v ON v.id = c.model_variant_id
				WHERE COALESCE(c.model_id, v.model_id) = ? AND c.superseded_at IS %s NULL ORDER BY 2, 1, 4, 5""";
		List<Claim> current = jdbc.sql(sql.formatted("")).param(modelId).query((rs, n) -> claim(rs)).list();
		List<Claim> history = jdbc.sql(sql.formatted("NOT")).param(modelId).query((rs, n) -> claim(rs)).list();
		List<JsonNode> conflicts = jdbc.sql("""
				SELECT jsonb_build_object('field', f.field_key, 'subject', f.subject_type, 'claims', f.claims)::text
				FROM field_conflicts_v f LEFT JOIN model_variants v ON v.id = f.subject_id
				WHERE f.subject_id = ? OR v.model_id = ?""")
			.params(modelId, modelId).query((rs, n) -> json(rs.getString(1))).list();
		return new Provenance(current, history, conflicts);
	}

	// ------------------------------------------------------------------ endpoints and prices

	private static final String ENDPOINT_SELECT = """
			SELECT e.id, e.model_id, m.slug AS model_slug, e.provider_id, p.slug AS provider_slug, e.provider_name_raw,
			       e.external_model_id, e.external_tag, e.quantization, e.context_length_tokens, e.max_prompt_tokens,
			       e.max_completion_tokens, e.supported_parameters::text AS params, e.status_raw, e.listing_status, e.last_seen_at
			FROM endpoints e JOIN models m ON m.id = e.model_id LEFT JOIN providers p ON p.id = e.provider_id
			""";

	public List<Endpoint> endpointsOfModel(UUID modelId, boolean includeNotSeen) {
		return jdbc.sql(ENDPOINT_SELECT + " WHERE e.model_id = ?" + (includeNotSeen ? "" : " AND e.listing_status = 'listed'")
				+ " ORDER BY e.provider_name_raw, e.external_tag")
			.param(modelId).query((rs, n) -> endpoint(rs)).list();
	}

	public PageResponse<Endpoint> endpointsOfProvider(UUID providerId, int page, int size) {
		PageResponse.check(page, size);
		long total = jdbc.sql("SELECT count(*) FROM endpoints WHERE provider_id = ? AND listing_status = 'listed'")
			.param(providerId).query(Long.class).single();
		List<Endpoint> items = jdbc.sql(ENDPOINT_SELECT + " WHERE e.provider_id = ? AND e.listing_status = 'listed' ORDER BY m.slug, e.external_tag LIMIT ? OFFSET ?")
			.params(providerId, size, (long) page * size).query((rs, n) -> endpoint(rs)).list();
		return PageResponse.of(items, page, size, total);
	}

	public Optional<Endpoint> endpoint(UUID id) {
		return jdbc.sql(ENDPOINT_SELECT + " WHERE e.id = ?").param(id).query((rs, n) -> endpoint(rs)).optional();
	}

	public List<Price> priceHistory(UUID endpointId) {
		return prices(endpointId, false);
	}

	private List<Price> prices(UUID endpointId, boolean currentOnly) {
		return jdbc.sql("""
				SELECT component, component_raw, unit, currency, amount, raw_value, is_variable, tier_min_prompt_tokens,
				       tier_conditions::text AS cond, valid_from, valid_to
				FROM endpoint_prices WHERE endpoint_id = ?""" + (currentOnly ? " AND valid_to IS NULL" : "")
				+ " ORDER BY component_raw, tier_min_prompt_tokens NULLS FIRST, cond NULLS FIRST, valid_from")
			.param(endpointId)
			.query((rs, n) -> {
				BigDecimal amount = rs.getBigDecimal("amount");
				return new Price(rs.getString("component"), rs.getString("component_raw"), rs.getString("unit"),
						rs.getString("currency"), amount == null ? null : amount.toPlainString(), rs.getString("raw_value"),
						rs.getBoolean("is_variable"), (Long) rs.getObject("tier_min_prompt_tokens"), json(rs.getString("cond")),
						rs.getObject("valid_from", OffsetDateTime.class), rs.getObject("valid_to", OffsetDateTime.class));
			})
			.list();
	}

	// ------------------------------------------------------------------ organizations, providers, sources

	public PageResponse<Organization> organizations(String q, int page, int size) {
		PageResponse.check(page, size);
		String where = q == null || q.isBlank() ? "" : " WHERE o.slug LIKE ? OR lower(o.display_name) LIKE ?";
		List<Object> params = new ArrayList<>();
		if (!where.isEmpty()) {
			String like = "%" + q.strip().toLowerCase() + "%";
			params.add(like);
			params.add(like);
		}
		long total = jdbc.sql("SELECT count(*) FROM organizations o" + where).params(params).query(Long.class).single();
		List<Object> p2 = new ArrayList<>(params);
		p2.add(size);
		p2.add((long) page * size);
		List<Organization> items = jdbc.sql("""
				SELECT o.id, o.slug, o.display_name,
				       (SELECT count(*) FROM models m WHERE m.creator_organization_id = o.id AND m.merged_into_model_id IS NULL) AS models
				FROM organizations o""" + where + " ORDER BY o.slug LIMIT ? OFFSET ?")
			.params(p2).query((rs, n) -> new Organization(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getInt(4))).list();
		return PageResponse.of(items, page, size, total);
	}

	public Optional<Organization> organization(UUID id) {
		return jdbc.sql("""
				SELECT o.id, o.slug, o.display_name,
				       (SELECT count(*) FROM models m WHERE m.creator_organization_id = o.id AND m.merged_into_model_id IS NULL)
				FROM organizations o WHERE o.id = ?""")
			.param(id).query((rs, n) -> new Organization(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getInt(4))).optional();
	}

	private static final String PROVIDER_SELECT = """
			SELECT p.id, p.slug, p.display_name, p.provider_type, p.headquarters, p.datacenters::text AS dc, p.privacy_policy_url,
			       p.terms_of_service_url, p.status_page_url, p.listing_status,
			       (SELECT count(*) FROM endpoints e WHERE e.provider_id = p.id AND e.listing_status = 'listed') AS endpoints
			FROM providers p
			""";

	public PageResponse<Provider> providers(String q, int page, int size) {
		PageResponse.check(page, size);
		String where = q == null || q.isBlank() ? "" : " WHERE p.slug LIKE ? OR lower(p.display_name) LIKE ?";
		List<Object> params = new ArrayList<>();
		if (!where.isEmpty()) {
			String like = "%" + q.strip().toLowerCase() + "%";
			params.add(like);
			params.add(like);
		}
		long total = jdbc.sql("SELECT count(*) FROM providers p" + where).params(params).query(Long.class).single();
		List<Object> p2 = new ArrayList<>(params);
		p2.add(size);
		p2.add((long) page * size);
		List<Provider> items = jdbc.sql(PROVIDER_SELECT + where + " ORDER BY p.slug LIMIT ? OFFSET ?").params(p2)
			.query((rs, n) -> provider(rs)).list();
		return PageResponse.of(items, page, size, total);
	}

	public Optional<Provider> provider(UUID id) {
		return jdbc.sql(PROVIDER_SELECT + " WHERE p.id = ?").param(id).query((rs, n) -> provider(rs)).optional();
	}

	public List<Source> sources() {
		return jdbc.sql("""
				SELECT s.source_key, s.display_name, s.source_type, s.reuse_status, s.sync_enabled, s.attribution_text, s.terms_url,
				       (SELECT max(r.finished_at) FROM sync_runs r WHERE r.source_id = s.id AND r.status = 'succeeded' AND NOT r.dry_run)
				FROM sources s ORDER BY s.source_key""")
			.query((rs, n) -> new Source(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getBoolean(5),
					rs.getString(6), rs.getString(7), rs.getObject(8, OffsetDateTime.class)))
			.list();
	}

	// ------------------------------------------------------------------ mapping helpers

	private ModelSummary summary(ResultSet rs) throws SQLException {
		return new ModelSummary(rs.getObject("id", UUID.class), rs.getString("slug"), rs.getString("display_name"),
				rs.getString("creator"), rs.getString("model_kind"), (Long) rs.getObject("context_length_tokens"),
				rs.getString("openness_status"), rs.getString("listing_status"), rs.getInt("listed_endpoints"),
				strings(rs, "inputs"), strings(rs, "outputs"), strings(rs, "sources"), rs.getObject("updated_at", OffsetDateTime.class));
	}

	private Endpoint endpoint(ResultSet rs) throws SQLException {
		UUID id = rs.getObject("id", UUID.class);
		return new Endpoint(id, rs.getObject("model_id", UUID.class), rs.getString("model_slug"), rs.getObject("provider_id", UUID.class),
				rs.getString("provider_slug"), rs.getString("provider_name_raw"), rs.getString("external_model_id"),
				rs.getString("external_tag"), rs.getString("quantization"), (Long) rs.getObject("context_length_tokens"),
				(Long) rs.getObject("max_prompt_tokens"), (Long) rs.getObject("max_completion_tokens"), json(rs.getString("params")),
				(Integer) rs.getObject("status_raw"), rs.getString("listing_status"), rs.getObject("last_seen_at", OffsetDateTime.class),
				prices(id, true));
	}

	private Provider provider(ResultSet rs) throws SQLException {
		return new Provider(rs.getObject("id", UUID.class), rs.getString("slug"), rs.getString("display_name"),
				rs.getString("provider_type"), rs.getString("headquarters"), json(rs.getString("dc")),
				rs.getString("privacy_policy_url"), rs.getString("terms_of_service_url"), rs.getString("status_page_url"),
				rs.getString("listing_status"), rs.getInt("endpoints"));
	}

	private Claim claim(ResultSet rs) throws SQLException {
		return new Claim(rs.getString(1), rs.getString(2), json(rs.getString(3)), rs.getString(4),
				rs.getObject(5, OffsetDateTime.class), rs.getObject(6, OffsetDateTime.class));
	}

	private static List<String> strings(ResultSet rs, String column) throws SQLException {
		java.sql.Array a = rs.getArray(column);
		return a == null ? List.of() : List.of((String[]) a.getArray());
	}

	private JsonNode json(String text) {
		return text == null ? null : mapper.readTree(text);
	}

	private static void check(String value, Set<String> allowed, String name) {
		if (value != null && !allowed.contains(value)) {
			throw new BadRequestException(name + " must be one of " + allowed);
		}
	}
}
