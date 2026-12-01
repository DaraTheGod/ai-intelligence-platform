package com.aiplatform.integrations.huggingface;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.aiplatform.catalogue.CatalogueWriteRepository;
import com.aiplatform.catalogue.CatalogueWriteRepository.HfVariantData;
import com.aiplatform.catalogue.CatalogueWriteRepository.ModelData;
import com.aiplatform.catalogue.CatalogueWriteRepository.Target;
import com.aiplatform.catalogue.CatalogueWriteRepository.TargetKind;
import com.aiplatform.catalogue.CatalogueWriteRepository.Upserted;
import com.aiplatform.common.json.CanonicalJson;
import com.aiplatform.identity.CandidateService;
import com.aiplatform.identity.IdentityProperties;
import com.aiplatform.identity.IdentityResolver;
import com.aiplatform.integrations.huggingface.HuggingFaceNormalizer.BaseModelRef;
import com.aiplatform.integrations.huggingface.HuggingFaceNormalizer.HfRepo;
import com.aiplatform.integrations.huggingface.HuggingFaceNormalizer.Relation;
import com.aiplatform.sources.ClaimWriter;
import com.aiplatform.sources.ClaimWriter.Claim;
import com.aiplatform.sources.ClaimWriter.Subject;
import com.aiplatform.sources.ClaimWriter.SubjectType;
import com.aiplatform.sources.SourceRecordWriter;
import com.aiplatform.sources.SourceRecordWriter.SourceRecordInput;
import com.aiplatform.sources.SourceRecordWriter.StoredRecord;
import com.aiplatform.sources.SyncContext;
import com.aiplatform.sources.WriteOutcome;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * Stores ONE Hugging Face repo, and previews what storing it would do. Shared by the "models" and
 * "linked-repos" jobs so both apply exactly the same identity rules (P-12) and provenance.
 */
@Component
public class HuggingFaceRepoImporter {

	static final String RECORD_TYPE = "hf_model";
	static final String VARIANT_PREFIX = "huggingface:";

	/** Variant claims: field_key → JSON path in the repo record (stored with the path, for provenance). */
	static final Map<String, String> CLAIM_PATHS = Map.ofEntries(
			Map.entry("license_name", "cardData.license_name"), Map.entry("license_link", "cardData.license_link"),
			Map.entry("parameter_count", "safetensors.total"), Map.entry("gated", "gated"),
			Map.entry("languages", "cardData.language"), Map.entry("pipeline_tag", "pipeline_tag"),
			Map.entry("library_name", "cardData.library_name"), Map.entry("repo_created_at", "createdAt"),
			Map.entry("repo_last_modified", "lastModified"), Map.entry("repo_sha", "sha"),
			Map.entry("base_model", "cardData.base_model"));

	/** What importing a repo would do (dry run). */
	public enum Preview { ALREADY_LINKED, EXPLICIT_REFERENCE, EXACT_SLUG, NEW_MODEL, CONFLICT_REVIEW }

	private final HuggingFaceClient client;
	private final SourceRecordWriter records;
	private final CatalogueWriteRepository catalogue;
	private final ClaimWriter claims;
	private final IdentityResolver identity;
	private final CandidateService candidates;
	private final IdentityProperties identityProps;

	public HuggingFaceRepoImporter(HuggingFaceClient client, SourceRecordWriter records, CatalogueWriteRepository catalogue,
			ClaimWriter claims, IdentityResolver identity, CandidateService candidates, IdentityProperties identityProps) {
		this.client = client;
		this.records = records;
		this.catalogue = catalogue;
		this.claims = claims;
		this.identity = identity;
		this.candidates = candidates;
		this.identityProps = identityProps;
	}

	/** Read-only: how the identity rules would place this repo. Writes nothing. */
	public Preview preview(UUID huggingFace, UUID openRouter, String repoId) {
		return preview(huggingFace, openRouter, repoId, List.of());
	}

	public Preview preview(UUID huggingFace, UUID openRouter, String repoId, List<String> alsoKnownAs) {
		IdentityResolver.Resolution r = identity.forHuggingFace(huggingFace, openRouter, repoId, alsoKnownAs);
		if (!r.conflictsWith().isEmpty()) {
			return Preview.CONFLICT_REVIEW;
		}
		if (r.modelId() == null) {
			return Preview.NEW_MODEL;
		}
		return switch (r.matchMethod()) {
			case "explicit_reference" -> Preview.EXPLICIT_REFERENCE;
			case "exact_slug" -> Preview.EXACT_SLUG;
			default -> Preview.ALREADY_LINKED;
		};
	}

	/** Stores one repo (call inside a transaction). */
	public WriteOutcome store(SyncContext ctx, HfRepo r, JsonNode json, UUID openRouter, Instant now,
			Set<UUID> seenVariants, Map<String, UUID> modelOfRepo) {
		return store(ctx, r, json, openRouter, now, seenVariants, modelOfRepo, List.of());
	}

	/** @param alsoKnownAs earlier repo ids still used by other sources (renamed repos); linked to the same variant */
	public WriteOutcome store(SyncContext ctx, HfRepo r, JsonNode json, UUID openRouter, Instant now,
			Set<UUID> seenVariants, Map<String, UUID> modelOfRepo, List<String> alsoKnownAs) {
		StoredRecord rec = records.upsert(new SourceRecordInput(ctx.sourceId(), RECORD_TYPE, r.repoId(),
				client.repoApiUrl(r.repoId()), withoutVolatileFields(json), now, r.lastModified(),
				HuggingFaceNormalizer.NORMALIZATION_VERSION, ctx.runId()));

		Upserted org = catalogue.ensureOrganization(identityProps.organizationSlugForHfAuthor(r.author()));
		catalogue.ensureExternalId(ctx.sourceId(), "hf_author", r.author(), new Target(TargetKind.ORGANIZATION, org.id()),
				"source_native", now);

		IdentityResolver.Resolution res = identity.forHuggingFace(ctx.sourceId(), openRouter, r.repoId(), alsoKnownAs);
		String repoName = r.repoId().substring(r.repoId().indexOf('/') + 1);
		ModelData data = new ModelData(res.newSlug(), repoName, org.id(), null, null, null, null);
		UUID modelId;
		boolean created = false;
		boolean changed;
		if (res.modelId() == null) {
			modelId = catalogue.createModel(data, now);
			created = true;
			changed = true;
		}
		else {
			modelId = res.modelId();
			changed = catalogue.updateModel(modelId, data, false, now);   // a repo name never replaces OpenRouter's name
		}
		modelOfRepo.put(r.repoId(), modelId);
		if (!"unknown".equals(r.opennessStatus())) {
			changed |= catalogue.setOpenness(modelId, r.opennessStatus());
		}
		for (UUID other : res.conflictsWith()) {
			candidates.suggest(modelId, other, res.conflictReason(), "{\"hf_repo\":\"" + r.repoId() + "\"}");
			ctx.warning(r.repoId(), "IDENTITY_CONFLICT", null,
					"Possible duplicate kept separate for owner review (" + res.conflictReason() + ")");
		}

		Upserted variant = catalogue.upsertHfVariant(modelId, variantType(r), VARIANT_PREFIX + r.repoId().toLowerCase(Locale.ROOT),
				r.repoId(), new HfVariantData(format(json, r), r.parameterCount(),
						r.licenseValue(), r.licenseName(), r.licenseLink(), r.licenseOrigin(), r.gatedMode(), r.sha(),
						r.pipelineTag(), r.libraryName(), jsonArray(r.languages()), jsonArray(r.tags()), r.createdAt(),
						r.lastModified()), now);
		seenVariants.add(variant.id());
		var link = catalogue.ensureExternalId(ctx.sourceId(), "hf_repo_id", r.repoId(),
				new Target(TargetKind.MODEL_VARIANT, variant.id()), res.matchMethod(), now);
		records.linkExternalId(rec.id(), link.id());
		for (String oldName : alsoKnownAs) {
			var old = catalogue.ensureExternalId(ctx.sourceId(), "hf_repo_id", oldName,
					new Target(TargetKind.MODEL_VARIANT, variant.id()), res.matchMethod(), now);
			if (old.conflict()) {
				ctx.warning(oldName, "ID_LINK_CONFLICT", null, "Earlier repo name already points elsewhere; existing link kept");
			}
		}

		boolean claimsChanged = writeClaims(ctx, json, r, variant.id(), rec.id(), now);
		var modalities = catalogue.replaceModalities(modelId, "hf_pipeline_tag_mapping", HuggingFaceNormalizer.modalities(r.pipelineTag()));

		if (created || variant.created()) {
			return WriteOutcome.INSERTED;
		}
		return changed || variant.changed() || claimsChanged || modalities.changed() || rec.outcome() == WriteOutcome.UPDATED
				? WriteOutcome.UPDATED : WriteOutcome.UNCHANGED;
	}

	/** Links finetune/merge lineage for stored repos whose parent is in the catalogue (quantized/adapter excluded). */
	public void linkLineage(UUID huggingFace, List<HfRepo> repos, Map<String, UUID> modelOfRepo) {
		for (HfRepo r : repos) {
			UUID child = modelOfRepo.get(r.repoId());
			if (child == null) {
				continue;
			}
			for (BaseModelRef ref : r.baseModels()) {
				if (ref.relation() == Relation.QUANTIZED || ref.relation() == Relation.ADAPTER) {
					continue;
				}
				identity.modelForRepoReference(huggingFace, ref.repoId()).ifPresent(parent -> catalogue.ensureLineage(
						child, parent, relationWord(ref.relation()),
						ref.relation() == Relation.UNSPECIFIED ? "hf_card_data_base_model" : "hf_base_model_tag", huggingFace));
			}
		}
	}

	private boolean writeClaims(SyncContext ctx, JsonNode json, HfRepo r, UUID variantId, UUID recordId, Instant now) {
		Subject subject = new Subject(SubjectType.MODEL_VARIANT, variantId);
		boolean changed = false;
		String licensePath = "hf_tag".equals(r.licenseOrigin()) ? "$.tags[license:*]" : "$.cardData.license";
		changed |= isChange(claims.write(new Claim(subject, "license", r.licenseValue() == null ? null
				: JsonNodeFactory.instance.stringNode(r.licenseValue()), ctx.sourceId(), recordId, licensePath, now)));
		for (Map.Entry<String, String> f : CLAIM_PATHS.entrySet()) {
			changed |= isChange(claims.write(new Claim(subject, f.getKey(), stated(json.at("/" + f.getValue().replace('.', '/'))),
					ctx.sourceId(), recordId, "$." + f.getValue(), now)));
		}
		return changed;
	}

	/** Popularity counters change daily and are not stored (DECISIONS #44); without this every rerun would look "changed". */
	static final List<String> VOLATILE_FIELDS = List.of("downloads", "downloadsAllTime", "likes", "trendingScore");

	static JsonNode withoutVolatileFields(JsonNode json) {
		JsonNode copy = json.deepCopy();
		if (copy instanceof tools.jackson.databind.node.ObjectNode o) {
			VOLATILE_FIELDS.forEach(o::remove);
		}
		return copy;
	}

	/** Read-only: the model the identity rules would place this repo in (null = a new model). */
	public UUID previewModel(UUID huggingFace, UUID openRouter, String repoId, List<String> alsoKnownAs) {
		return identity.forHuggingFace(huggingFace, openRouter, repoId, alsoKnownAs).modelId();
	}

	/** G4 (DECISIONS #57): OpenRouter-linked quantized repos are stored, marked as quantized weights. */
	static String variantType(HfRepo r) {
		return r.isQuantizedWeights() ? "weights_quantized" : "weights_original";
	}

	/** File format only where the repo states it: safetensors metadata, or the "gguf" tag. */
	static String format(JsonNode json, HfRepo r) {
		if (json.path("safetensors").isObject()) {
			return "safetensors";
		}
		return r.tags().contains("gguf") ? "gguf" : null;
	}

	private static boolean isChange(WriteOutcome o) {
		return o != WriteOutcome.UNCHANGED && o != WriteOutcome.NONE;
	}

	private static JsonNode stated(JsonNode v) {
		if (v == null || v.isMissingNode() || v.isNull() || (v.isString() && v.asString().isBlank())) {
			return null;
		}
		return v;
	}

	private static String jsonArray(List<String> values) {
		if (values == null || values.isEmpty()) {
			return null;
		}
		var arr = JsonNodeFactory.instance.arrayNode();
		values.forEach(arr::add);
		return CanonicalJson.toCanonicalString(arr);
	}

	private static String relationWord(Relation r) {
		return switch (r) {
			case FINETUNE -> "finetune";
			case MERGE -> "merge";
			case ADAPTER -> "adapter";
			default -> "other";
		};
	}
}
