package com.aiplatform.integrations.openrouter;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.aiplatform.catalogue.CatalogueWriteRepository.ModalityRow;
import tools.jackson.databind.JsonNode;

/**
 * Pure functions that turn OpenRouter JSON into our neutral values. No database, no network:
 * every rule here is unit-tested and documented, and nothing is guessed.
 */
public final class OpenRouterNormalizer {

	/** Bump when the mapping rules change, so stored records show which rules produced them. */
	public static final int NORMALIZATION_VERSION = 1;

	/** Our controlled vocabulary (V3 CHECK). Words OpenRouter uses that are not here are stored as "other" + raw word. */
	static final Set<String> KNOWN_MODALITIES = Set.of("text", "image", "audio", "video", "file", "embeddings");

	/**
	 * Model-level fields kept as provenance claims: field_key → JSON path in the OpenRouter model object.
	 * Prices are NOT here: they belong to endpoints (slice 5).
	 */
	static final Map<String, String> MODEL_CLAIM_FIELDS = Map.ofEntries(
			Map.entry("name", "name"),
			Map.entry("description", "description"),
			Map.entry("context_length", "context_length"),
			Map.entry("knowledge_cutoff", "knowledge_cutoff"),
			Map.entry("openrouter_listed_at", "created"),     // OpenRouter's listing date, NOT a release date
			Map.entry("expiration_date", "expiration_date"),
			Map.entry("hugging_face_id", "hugging_face_id"),
			Map.entry("architecture", "architecture"),
			Map.entry("supported_parameters", "supported_parameters"),
			Map.entry("default_parameters", "default_parameters"),
			Map.entry("top_provider", "top_provider"),
			Map.entry("per_request_limits", "per_request_limits"),
			Map.entry("reasoning", "reasoning"),
			Map.entry("supported_api_surfaces", "endpoints"));   // OpenRouter calls these "endpoints"; they are API routes

	private OpenRouterNormalizer() {
	}

	/** Text value or null. Empty strings count as "not stated" (seen in real data: hugging_face_id = ""). */
	public static String text(JsonNode node, String field) {
		JsonNode v = node.path(field);
		if (!v.isString()) {
			return null;
		}
		String s = v.asString().strip();
		return s.isEmpty() ? null : s;
	}

	/** Positive whole number or null. */
	public static Long positiveLong(JsonNode node, String field) {
		JsonNode v = node.path(field);
		if (v.isIntegralNumber() && v.asLong() > 0) {
			return v.asLong();
		}
		return null;
	}

	/**
	 * Router = a model that picks other models per request (price varies). Rule (from real data, 2026-12-01):
	 * the author is "openrouter", or OpenRouter lists a prompt/completion price of "-1" (its "variable price" marker).
	 */
	public static boolean isRouter(OpenRouterModelId id, JsonNode model) {
		if ("openrouter".equals(id.author())) {
			return true;
		}
		JsonNode pricing = model.path("pricing");
		return isNegative(pricing.path("prompt")) || isNegative(pricing.path("completion"));
	}

	private static boolean isNegative(JsonNode price) {
		return price.isString() && price.asString().strip().startsWith("-");
	}

	/**
	 * Display name for a model that is only listed as an offering (e.g. only "x/y:batch" exists).
	 * OpenRouter appends " (batch)" / " (free)" to such names; only that exact suffix is removed.
	 */
	public static String baseDisplayName(String offeringName, String offering) {
		if (offeringName == null) {
			return null;
		}
		String suffix = " (" + offering + ")";
		return offeringName.regionMatches(true, offeringName.length() - suffix.length(), suffix, 0, suffix.length())
				? offeringName.substring(0, offeringName.length() - suffix.length()).strip()
				: offeringName;
	}

	/** Input/output modalities from {@code architecture}; unknown words become "other" with the raw word kept. */
	public static List<ModalityRow> modalities(JsonNode model) {
		List<ModalityRow> rows = new ArrayList<>();
		JsonNode arch = model.path("architecture");
		add(rows, "input", arch.path("input_modalities"));
		add(rows, "output", arch.path("output_modalities"));
		return rows;
	}

	private static void add(List<ModalityRow> rows, String direction, JsonNode words) {
		if (!words.isArray()) {
			return;
		}
		for (JsonNode w : words.values()) {
			if (w.isString() && !w.asString().isBlank()) {
				String raw = w.asString().strip();
				String vocab = KNOWN_MODALITIES.contains(raw.toLowerCase()) ? raw.toLowerCase() : "other";
				rows.add(new ModalityRow(direction, vocab, raw));
			}
		}
	}

	/** Alias target slug ({@code alias_target.slug}); in real data it is an object {name, slug}. */
	public static String aliasTargetSlug(JsonNode model) {
		JsonNode t = model.path("alias_target");
		if (t.isObject()) {
			return text(t, "slug");
		}
		return t.isString() && !t.asString().isBlank() ? t.asString().strip() : null;
	}
}
