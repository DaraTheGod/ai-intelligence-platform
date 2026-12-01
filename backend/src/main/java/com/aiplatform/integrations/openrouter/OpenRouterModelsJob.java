package com.aiplatform.integrations.openrouter;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

import com.aiplatform.catalogue.CatalogueWriteRepository;
import com.aiplatform.catalogue.CatalogueWriteRepository.ExternalIdLink;
import com.aiplatform.catalogue.CatalogueWriteRepository.ModalityResult;
import com.aiplatform.catalogue.CatalogueWriteRepository.ModalityRow;
import com.aiplatform.catalogue.CatalogueWriteRepository.ModelData;
import com.aiplatform.catalogue.CatalogueWriteRepository.Target;
import com.aiplatform.catalogue.CatalogueWriteRepository.TargetKind;
import com.aiplatform.catalogue.CatalogueWriteRepository.Upserted;
import com.aiplatform.common.json.CanonicalJson;
import com.aiplatform.identity.CandidateService;
import com.aiplatform.identity.IdentityResolver;
import com.aiplatform.sources.SourceRepository;
import com.aiplatform.sources.ClaimWriter;
import com.aiplatform.sources.ClaimWriter.Claim;
import com.aiplatform.sources.ClaimWriter.Subject;
import com.aiplatform.sources.ClaimWriter.SubjectType;
import com.aiplatform.sources.SourceRecordWriter;
import com.aiplatform.sources.SourceRecordWriter.SourceRecordInput;
import com.aiplatform.sources.SourceRecordWriter.StoredRecord;
import com.aiplatform.sources.SyncContext;
import com.aiplatform.sources.SyncJob;
import com.aiplatform.sources.WriteOutcome;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Job "openrouter / models": one anonymous GET /models?output_modalities=all (all 734 models on 2026-12-01).
 * <p>
 * Order matters and is fixed, so results are deterministic:
 * <ol>
 *   <li><b>Models</b> ("author/slug"): organization, model, "api_listing" variant, identifiers, claims, modalities.</li>
 *   <li><b>Offerings</b> ("author/slug:free", ":batch"): linked to the same model. If OpenRouter lists only
 *       offerings of a model, ONE representative (alphabetically first) creates the model.</li>
 *   <li><b>Aliases</b> ("~author/slug"): linked to their target model; skipped with a note if the target is not listed.</li>
 * </ol>
 * Prices are not processed here; they are per endpoint (slice 5). Each item is its own transaction.
 */
@Component
public class OpenRouterModelsJob implements SyncJob {

	static final String RECORD_TYPE = "openrouter_model";
	static final String VARIANT_PREFIX = "openrouter:";

	private final OpenRouterClient client;
	private final SourceRecordWriter records;
	private final CatalogueWriteRepository catalogue;
	private final ClaimWriter claims;
	private final TransactionTemplate tx;
	private final Clock clock;
	private final IdentityResolver identity;
	private final CandidateService candidates;
	private final SourceRepository sources;

	public OpenRouterModelsJob(OpenRouterClient client, SourceRecordWriter records, CatalogueWriteRepository catalogue,
			ClaimWriter claims, TransactionTemplate tx, Clock clock, IdentityResolver identity,
			CandidateService candidates, SourceRepository sources) {
		this.client = client;
		this.records = records;
		this.catalogue = catalogue;
		this.claims = claims;
		this.tx = tx;
		this.clock = clock;
		this.identity = identity;
		this.candidates = candidates;
		this.sources = sources;
	}

	@Override
	public String sourceKey() {
		return "openrouter";
	}

	@Override
	public String jobType() {
		return "models";
	}

	private record Item(OpenRouterModelId id, JsonNode json) {
	}

	@Override
	public void run(SyncContext ctx) {
		ctx.phase("fetching");
		List<JsonNode> raw = client.listModels();
		Instant now = clock.instant();
		ctx.total(raw.size());

		// ---- classify (invalid ids are reported, never guessed) ----
		Map<String, Item> bases = new TreeMap<>();
		List<Item> offerings = new ArrayList<>();
		List<Item> aliases = new ArrayList<>();
		int failures = 0;
		for (JsonNode m : raw) {
			String rawId = OpenRouterNormalizer.text(m, "id");
			try {
				OpenRouterModelId id = OpenRouterModelId.parse(rawId);
				Item item = new Item(id, m);
				if (id.alias()) {
					aliases.add(item);
				}
				else if (id.isOffering()) {
					offerings.add(item);
				}
				else {
					bases.put(id.base(), item);
				}
			}
			catch (IllegalArgumentException e) {
				ctx.failed(rawId, "INVALID_MODEL_ID", null, "Model id is not 'author/slug'");
				failures++;
			}
		}
		offerings.sort(Comparator.comparing(i -> i.id().raw()));
		aliases.sort(Comparator.comparing(i -> i.id().raw()));

		if (ctx.dryRun()) {
			dryRun(ctx, bases.values(), offerings, aliases);
			return;
		}

		// ---- store ----
		Set<UUID> seenVariants = new HashSet<>();
		Set<String> representedBases = new HashSet<>(bases.keySet());
		Map<String, UUID> modelOfBase = new java.util.HashMap<>();
		UUID huggingFace = sources.requireId("huggingface");
		ctx.phase("storing models");
		for (Item item : bases.values()) {
			failures += storeSafely(ctx, item, () -> storeModel(ctx, item, null, now, seenVariants, modelOfBase, huggingFace));
		}
		ctx.phase("storing offerings (:free, :batch, ...)");
		for (Item item : offerings) {
			boolean representative = representedBases.add(item.id().base());   // first offering of an unlisted base
			failures += storeSafely(ctx, item, () -> representative
					? storeModel(ctx, item, item.id().offering(), now, seenVariants, modelOfBase, huggingFace)
					: storeOffering(ctx, item, now, modelOfBase));
		}
		ctx.phase("storing aliases");
		for (Item item : aliases) {
			failures += storeSafely(ctx, item, () -> storeAlias(ctx, item, now));
		}

		ctx.phase("looking for possible duplicates (owner review)");
		candidates.detectSimilarNames();
		if (failures == 0) {
			ctx.phase("marking models not seen");
			catalogue.markUnseenVariants(VARIANT_PREFIX, seenVariants);
		}
		else {
			ctx.warning(null, "NOT_SEEN_MARKING_SKIPPED", null,
					failures + " item(s) failed, so no models were marked 'not seen' in this run");
		}
	}

	/** Runs one item in its own transaction; a failure is recorded and the run continues. Returns 1 on failure. */
	private int storeSafely(SyncContext ctx, Item item, java.util.function.Supplier<WriteOutcome> work) {
		ctx.throwIfCancelled();
		try {
			WriteOutcome outcome = tx.execute(status -> work.get());
			if (outcome != null) {
				ctx.processed(outcome);
			}
			return 0;
		}
		catch (RuntimeException e) {
			ctx.failed(item.id().raw(), "MODEL_STORE_FAILED", null, e.getClass().getSimpleName() + ": could not store this model");
			return 1;
		}
	}

	/**
	 * Stores a model from its OpenRouter entry. {@code offering} is non-null when the model is only listed as an
	 * offering (then the " (free)"/" (batch)" suffix is removed from the name).
	 */
	private WriteOutcome storeModel(SyncContext ctx, Item item, String offering, Instant now, Set<UUID> seenVariants,
			Map<String, UUID> modelOfBase, UUID huggingFaceSourceId) {
		OpenRouterModelId id = item.id();
		JsonNode m = item.json();
		StoredRecord rec = storeRecord(ctx, item, now);

		Upserted org = catalogue.ensureOrganization(id.author());
		catalogue.ensureExternalId(ctx.sourceId(), "openrouter_author", id.author(),
				new Target(TargetKind.ORGANIZATION, org.id()), "source_native", now);

		String name = OpenRouterNormalizer.text(m, "name");
		if (offering != null) {
			name = OpenRouterNormalizer.baseDisplayName(name, offering);
		}
		// Which model is this? (P-12 rules; same result whichever source synced first)
		IdentityResolver.Resolution res = identity.forOpenRouter(ctx.sourceId(), huggingFaceSourceId, id.raw(), id.base(),
				OpenRouterNormalizer.text(m, "hugging_face_id"));
		ModelData data = new ModelData(res.newSlug(), name != null ? name : id.base(), org.id(),
				OpenRouterNormalizer.isRouter(id, m) ? "router" : "model", OpenRouterNormalizer.text(m, "description"),
				OpenRouterNormalizer.positiveLong(m, "context_length"), OpenRouterNormalizer.text(m, "knowledge_cutoff"));
		Upserted model;
		if (res.modelId() == null) {
			model = new Upserted(catalogue.createModel(data, now), true, true);
		}
		else {
			boolean changed = catalogue.updateModel(res.modelId(), data, true, now);   // OpenRouter's name is authoritative
			if (res.preferredSlug() != null) {
				changed |= catalogue.renameModelIfFree(res.modelId(), res.preferredSlug());
			}
			model = new Upserted(res.modelId(), false, changed);
		}
		modelOfBase.put(id.base(), model.id());
		for (UUID other : res.conflictsWith()) {
			candidates.suggest(model.id(), other, res.conflictReason(),
					"{\"openrouter_id\":\"" + id.raw() + "\",\"hugging_face_id\":\"" + String.valueOf(OpenRouterNormalizer.text(m, "hugging_face_id")) + "\"}");
			ctx.warning(id.raw(), "IDENTITY_CONFLICT", null, "Possible duplicate kept separate for owner review ("
					+ res.conflictReason() + ")");
		}

		ExternalIdLink link = catalogue.ensureExternalId(ctx.sourceId(), "openrouter_model_id", id.raw(),
				new Target(TargetKind.MODEL, model.id()), res.matchMethod(), now);
		if (link.conflict()) {
			ctx.warning(id.raw(), "ID_LINK_CONFLICT", null,
					"openrouter_model_id already points to a different catalogue entry; existing link kept (no silent merge)");
		}
		Upserted variant = catalogue.upsertVariant(model.id(), "api_listing", VARIANT_PREFIX + id.base(), name, now);
		seenVariants.add(variant.id());
		String canonical = OpenRouterNormalizer.text(m, "canonical_slug");
		if (canonical != null) {
			link(ctx, "openrouter_canonical_slug", canonical, new Target(TargetKind.MODEL_VARIANT, variant.id()), now);
		}
		records.linkExternalId(rec.id(), link.id());

		boolean claimsChanged = false;
		Subject subject = new Subject(SubjectType.MODEL, model.id());
		for (Map.Entry<String, String> f : OpenRouterNormalizer.MODEL_CLAIM_FIELDS.entrySet()) {
			WriteOutcome o = claims.write(new Claim(subject, f.getKey(), stated(m.path(f.getValue())), ctx.sourceId(),
					rec.id(), "$." + f.getValue(), now));
			claimsChanged |= o != WriteOutcome.UNCHANGED && o != WriteOutcome.NONE;
		}
		ModalityResult modalities = catalogue.replaceModalities(model.id(), "openrouter_architecture",
				OpenRouterNormalizer.modalities(m));
		for (ModalityRow r : modalities.collisions()) {
			ctx.warning(id.raw(), "MODALITY_NOT_STORED", null, "Modality '" + r.rawValue() + "' (" + r.direction()
					+ ") collides with another 'other' word; it is still kept in the architecture claim");
		}

		if (model.created()) {
			return WriteOutcome.INSERTED;
		}
		boolean changed = rec.outcome() == WriteOutcome.UPDATED || model.changed() || variant.changed() || claimsChanged
				|| modalities.changed();
		return changed ? WriteOutcome.UPDATED : WriteOutcome.UNCHANGED;
	}

	/** An offering whose base model is listed: only its identifier and raw record are stored. */
	private WriteOutcome storeOffering(SyncContext ctx, Item item, Instant now, Map<String, UUID> modelOfBase) {
		UUID modelId = java.util.Optional.ofNullable(modelOfBase.get(item.id().base()))
			.or(() -> identity.modelOfExternalId(ctx.sourceId(), "openrouter_model_id", item.id().base()))
			.orElseThrow(() -> new IllegalStateException("base model missing for offering"));
		StoredRecord rec = storeRecord(ctx, item, now);
		ExternalIdLink link = link(ctx, "openrouter_model_id", item.id().raw(), new Target(TargetKind.MODEL, modelId), now);
		records.linkExternalId(rec.id(), link.id());
		return link.created() ? WriteOutcome.INSERTED : rec.outcome() == WriteOutcome.UPDATED ? WriteOutcome.UPDATED : WriteOutcome.UNCHANGED;
	}

	/** An alias: linked to the model it points to. Never creates a model. */
	private WriteOutcome storeAlias(SyncContext ctx, Item item, Instant now) {
		String targetSlug = OpenRouterNormalizer.aliasTargetSlug(item.json());
		UUID modelId = null;
		if (targetSlug != null) {
			try {
				String target = OpenRouterModelId.parse(targetSlug).base();
				modelId = identity.modelOfExternalId(ctx.sourceId(), "openrouter_model_id", target).orElse(null);
			}
			catch (IllegalArgumentException ignored) {
				// invalid target id: handled below as "not listed"
			}
		}
		if (modelId == null) {
			ctx.skipped(item.id().raw(), "ALIAS_TARGET_NOT_LISTED",
					"Alias points to '" + targetSlug + "', which is not in the OpenRouter catalogue; no model created");
			return null;   // already counted as skipped
		}
		StoredRecord rec = storeRecord(ctx, item, now);
		ExternalIdLink link = link(ctx, "openrouter_alias", item.id().raw(), new Target(TargetKind.MODEL, modelId), now);
		records.linkExternalId(rec.id(), link.id());
		return link.created() ? WriteOutcome.INSERTED : rec.outcome() == WriteOutcome.UPDATED ? WriteOutcome.UPDATED : WriteOutcome.UNCHANGED;
	}

	private StoredRecord storeRecord(SyncContext ctx, Item item, Instant now) {
		return records.upsert(new SourceRecordInput(ctx.sourceId(), RECORD_TYPE, item.id().raw(),
				client.urlOf(OpenRouterClient.MODELS_PATH), item.json(), now, null,
				OpenRouterNormalizer.NORMALIZATION_VERSION, ctx.runId()));
	}

	private ExternalIdLink link(SyncContext ctx, String idType, String externalId, Target target, Instant now) {
		ExternalIdLink link = catalogue.ensureExternalId(ctx.sourceId(), idType, externalId, target, "source_native", now);
		if (link.conflict()) {
			ctx.warning(externalId, "ID_LINK_CONFLICT", null,
					idType + " already points to a different catalogue entry; existing link kept (no silent merge)");
		}
		return link;
	}

	private void dryRun(SyncContext ctx, Iterable<Item> bases, List<Item> offerings, List<Item> aliases) {
		ctx.phase("dry run: comparing with stored data");
		Map<String, Map<String, Integer>> report = new LinkedHashMap<>();
		int routers = 0;
		for (Item i : bases) {
			routers += OpenRouterNormalizer.isRouter(i.id(), i.json()) ? 1 : 0;
			count(ctx, report, "models", i);
		}
		offerings.forEach(i -> count(ctx, report, "offerings", i));
		aliases.forEach(i -> count(ctx, report, "aliases", i));
		ObjectNode json = JsonNodeFactory.instance.objectNode();
		report.forEach((k, v) -> {
			ObjectNode o = json.putObject(k);
			v.forEach(o::put);
		});
		json.put("routers", routers);
		ctx.dryRunReport(CanonicalJson.toCanonicalString(json));
	}

	private void count(SyncContext ctx, Map<String, Map<String, Integer>> report, String group, Item i) {
		ctx.throwIfCancelled();
		WriteOutcome o = records.preview(ctx.sourceId(), RECORD_TYPE, i.id().raw(), i.json());
		report.computeIfAbsent(group, g -> new TreeMap<>()).merge(o.name().toLowerCase(), 1, Integer::sum);
		ctx.processed(o);
	}

	/** A source value that counts as "stated": not missing, not JSON null, not an empty string. */
	static JsonNode stated(JsonNode v) {
		if (v == null || v.isMissingNode() || v.isNull()) {
			return null;
		}
		if (v.isString() && v.asString().isBlank()) {
			return null;
		}
		return v;
	}
}
