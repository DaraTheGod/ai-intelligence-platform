package com.aiplatform.integrations.huggingface;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.aiplatform.catalogue.CatalogueWriteRepository.ModalityRow;
import tools.jackson.databind.JsonNode;

/**
 * Pure rules that turn a Hugging Face repo record into neutral values. Nothing is guessed:
 * every value records where it came from, and absent values stay null.
 */
public final class HuggingFaceNormalizer {

	public static final int NORMALIZATION_VERSION = 1;

	/** Derivative relations stated in tags like {@code base_model:finetune:Qwen/Qwen3-14B-Base}. */
	public enum Relation { FINETUNE, QUANTIZED, ADAPTER, MERGE, UNSPECIFIED }

	public record BaseModelRef(String repoId, Relation relation) {
	}

	/** Selected metadata of one repo. */
	public record HfRepo(String repoId, String author, String pipelineTag, String libraryName,
			String licenseValue, String licenseName, String licenseLink, String licenseOrigin,
			Long parameterCount, String gatedMode, List<String> languages, List<String> tags,
			List<BaseModelRef> baseModels, String sha, Instant createdAt, Instant lastModified,
			Long downloadsLast30Days) {

		/** P-11: quantized and adapter repos are derivatives, left for the Local AI Lab phase. */
		public boolean isExcludedDerivative() {
			return baseModels.stream().anyMatch(b -> b.relation() == Relation.QUANTIZED || b.relation() == Relation.ADAPTER)
					|| tags.contains("gguf");
		}

		/** Quantized weights (a "quantized" base-model relation, or GGUF files): stored as variant type weights_quantized. */
		public boolean isQuantizedWeights() {
			return baseModels.stream().anyMatch(b -> b.relation() == Relation.QUANTIZED) || tags.contains("gguf");
		}

		/** Public non-gated weights → open_weights; gated → open_weights_gated; unknown otherwise. Observed, not inferred from the license. */
		public String opennessStatus() {
			if (gatedMode == null) {
				return "unknown";
			}
			return "none".equals(gatedMode) ? "open_weights" : "open_weights_gated";
		}
	}

	/**
	 * Documented mapping from Hugging Face pipeline tags to our modalities (only the approved tags, P-11).
	 * Recorded with derived_from = 'hf_pipeline_tag_mapping'.
	 */
	static final Map<String, List<ModalityRow>> PIPELINE_MODALITIES = Map.of(
			"text-generation", List.of(new ModalityRow("input", "text", "text-generation"),
					new ModalityRow("output", "text", "text-generation")),
			"image-text-to-text", List.of(new ModalityRow("input", "text", "image-text-to-text"),
					new ModalityRow("input", "image", "image-text-to-text"),
					new ModalityRow("output", "text", "image-text-to-text")));

	private HuggingFaceNormalizer() {
	}

	public static HfRepo parse(JsonNode repo) {
		String id = text(repo.path("id"));
		if (id == null || id.indexOf('/') <= 0) {
			throw new IllegalArgumentException("Hugging Face repo without 'author/name' id");
		}
		JsonNode card = repo.path("cardData");
		List<String> tags = strings(repo.path("tags"));

		// License: cardData.license first, then a "license:x" tag. The origin is always recorded.
		String license = text(card.path("license"));
		String origin = license != null ? "hf_card_data" : null;
		if (license == null) {
			license = tags.stream().filter(t -> t.startsWith("license:")).map(t -> t.substring("license:".length()))
				.filter(s -> !s.isBlank()).findFirst().orElse(null);
			origin = license != null ? "hf_tag" : null;
		}

		JsonNode total = repo.path("safetensors").path("total");
		Long params = total.isIntegralNumber() && total.asLong() > 0 ? total.asLong() : null;

		return new HfRepo(id, id.substring(0, id.indexOf('/')), text(repo.path("pipeline_tag")),
				text(card.path("library_name")), license, text(card.path("license_name")), text(card.path("license_link")),
				origin, params, gated(repo.path("gated")), strings(card.path("language")), tags, baseModels(tags, card),
				text(repo.path("sha")), instant(repo.path("createdAt")), instant(repo.path("lastModified")),
				repo.path("downloads").isIntegralNumber() ? repo.path("downloads").asLong() : null);
	}

	/** HF "gated": false → none; "auto"/"manual" → same; anything else → unknown (null). */
	static String gated(JsonNode g) {
		if (g.isBoolean()) {
			return g.asBoolean() ? null : "none";   // plain 'true' has no documented mode
		}
		String s = text(g);
		return s != null && (s.equals("auto") || s.equals("manual")) ? s : null;
	}

	/** Base-model references from tags ("base_model:<rel>:<repo>" or "base_model:<repo>"), plus cardData.base_model. */
	static List<BaseModelRef> baseModels(List<String> tags, JsonNode card) {
		List<BaseModelRef> refs = new ArrayList<>();
		for (String t : tags) {
			if (!t.startsWith("base_model:")) {
				continue;
			}
			String rest = t.substring("base_model:".length());
			int colon = rest.indexOf(':');
			Relation rel = Relation.UNSPECIFIED;
			String repoId = rest;
			if (colon > 0) {
				String r = rest.substring(0, colon).toUpperCase(Locale.ROOT);
				try {
					rel = Relation.valueOf(r);
					repoId = rest.substring(colon + 1);
				}
				catch (IllegalArgumentException ignored) {
					// unknown relation word: keep whole value as the repo id only if it looks like one
				}
			}
			add(refs, repoId, rel);
		}
		for (String repoId : strings(card.path("base_model"))) {
			add(refs, repoId, Relation.UNSPECIFIED);
		}
		return refs;
	}

	private static void add(List<BaseModelRef> refs, String repoId, Relation rel) {
		if (repoId == null || repoId.indexOf('/') <= 0) {
			return;
		}
		boolean known = refs.stream().anyMatch(r -> r.repoId().equalsIgnoreCase(repoId));
		if (!known) {
			refs.add(new BaseModelRef(repoId, rel));
		}
		else if (rel != Relation.UNSPECIFIED) {
			refs.replaceAll(r -> r.repoId().equalsIgnoreCase(repoId) && r.relation() == Relation.UNSPECIFIED
					? new BaseModelRef(r.repoId(), rel) : r);
		}
	}

	public static List<ModalityRow> modalities(String pipelineTag) {
		return pipelineTag == null ? List.of() : PIPELINE_MODALITIES.getOrDefault(pipelineTag, List.of());
	}

	static String text(JsonNode v) {
		if (v == null || !v.isString()) {
			return null;
		}
		String s = v.asString().strip();
		return s.isEmpty() ? null : s;
	}

	/** A string or a list of strings → list (missing → empty). */
	static List<String> strings(JsonNode v) {
		List<String> out = new ArrayList<>();
		if (v == null) {
			return out;
		}
		if (v.isString()) {
			String s = text(v);
			if (s != null) {
				out.add(s);
			}
		}
		else if (v.isArray()) {
			for (JsonNode e : v.values()) {
				String s = text(e);
				if (s != null) {
					out.add(s);
				}
			}
		}
		return out;
	}

	static Instant instant(JsonNode v) {
		String s = text(v);
		if (s == null) {
			return null;
		}
		try {
			return Instant.parse(s);
		}
		catch (DateTimeParseException e) {
			return null;
		}
	}
}
