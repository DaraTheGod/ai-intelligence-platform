package com.aiplatform.integrations.huggingface;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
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
import com.aiplatform.common.http.ExternalCallException;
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
import com.aiplatform.sources.SourceRepository;
import com.aiplatform.sources.SyncContext;
import com.aiplatform.sources.SyncExceptions;
import com.aiplatform.sources.SyncJob;
import com.aiplatform.sources.WriteOutcome;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Job "huggingface / models": repos from the approved creator allow-list and pipeline tags (P-11).
 * <ul>
 *   <li><b>Dry run</b>: counts per organization (listed / would import / excluded derivatives / licenses); writes nothing.</li>
 *   <li><b>Real import</b>: only when {@code app.sources.huggingface.import-approved=true}, i.e. for the run the owner
 *       approved after the dry run (DECISIONS #29). Each repo is placed with the identity rules (P-12) so the same
 *       model is never duplicated: an OpenRouter model naming the repo gets it as a variant; an exact, unconflicted
 *       slug match is the same model; otherwise a new model. Lineage (finetune/merge) is linked afterwards; similar
 *       names become review candidates only.</li>
 * </ul>
 * README/model-card text is never copied; only selected metadata with its origin.
 */
@Component
public class HuggingFaceModelsJob implements SyncJob {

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

	private final HuggingFaceClient client;
	private final HuggingFaceProperties props;
	private final SourceRecordWriter records;
	private final CatalogueWriteRepository catalogue;
	private final ClaimWriter claims;
	private final IdentityResolver identity;
	private final CandidateService candidates;
	private final IdentityProperties identityProps;
	private final SourceRepository sources;
	private final TransactionTemplate tx;
	private final Clock clock;

	public HuggingFaceModelsJob(HuggingFaceClient client, HuggingFaceProperties props, SourceRecordWriter records,
			CatalogueWriteRepository catalogue, ClaimWriter claims, IdentityResolver identity, CandidateService candidates,
			IdentityProperties identityProps, SourceRepository sources, TransactionTemplate tx, Clock clock) {
		this.client = client;
		this.props = props;
		this.records = records;
		this.catalogue = catalogue;
		this.claims = claims;
		this.identity = identity;
		this.candidates = candidates;
		this.identityProps = identityProps;
		this.sources = sources;
		this.tx = tx;
		this.clock = clock;
	}

	@Override
	public String sourceKey() {
		return "huggingface";
	}

	@Override
	public String jobType() {
		return "models";
	}

	private record Listed(String org, HfRepo repo, JsonNode json) {
	}

	@Override
	public void run(SyncContext ctx) {
		if (!ctx.dryRun() && !props.importApproved()) {
			throw new SyncExceptions.SyncPreconditionException("Hugging Face import needs the owner's approval of the "
					+ "dry-run counts first; run a dry run, then start the approved run with app.sources.huggingface.import-approved=true");
		}
		ctx.total(props.organizations().size() * props.pipelineTags().size());
		ObjectNode report = JsonNodeFactory.instance.objectNode();
		ObjectNode perOrg = report.putObject("organizations");
		List<Listed> toImport = new ArrayList<>();
		Set<String> failedOrgs = new HashSet<>();
		int excluded = 0;
		int listed = 0;
		for (String org : props.organizations()) {
			int orgListed = 0;
			int orgImport = 0;
			int orgExcluded = 0;
			Map<String, Integer> licenses = new LinkedHashMap<>();
			for (String tag : props.pipelineTags()) {
				ctx.throwIfCancelled();
				ctx.phase((ctx.dryRun() ? "dry run: " : "") + "listing " + org + " / " + tag);
				List<JsonNode> repos;
				try {
					repos = client.listModels(org, tag);
				}
				catch (ExternalCallException e) {
					ctx.failed(org + "/" + tag, e);
					failedOrgs.add(org);
					continue;
				}
				for (JsonNode r : repos) {
					orgListed++;
					try {
						HfRepo repo = HuggingFaceNormalizer.parse(r);
						if (repo.isExcludedDerivative()) {
							orgExcluded++;
						}
						else {
							orgImport++;
							licenses.merge(repo.licenseValue() == null ? "unknown" : repo.licenseValue(), 1, Integer::sum);
							toImport.add(new Listed(org, repo, r));
						}
					}
					catch (IllegalArgumentException e) {
						ctx.warning(null, "INVALID_REPO", null, "A repo without a usable id was ignored (" + org + ")");
					}
				}
				if (ctx.dryRun()) {
					ctx.processed(WriteOutcome.NONE);
				}
			}
			ObjectNode o = perOrg.putObject(org);
			o.put("listed", orgListed);
			o.put("would_import", orgImport);
			o.put("excluded_derivatives", orgExcluded);
			ObjectNode lic = o.putObject("licenses");
			licenses.forEach(lic::put);
			if (orgListed == 0 && !failedOrgs.contains(org)) {
				ctx.warning(org, "ORGANIZATION_HAS_NO_MATCHING_REPOS", null,
						"No repos found for this organization and the approved pipeline tags (wrong name, or none match)");
			}
			listed += orgListed;
			excluded += orgExcluded;
		}
		report.put("listed", listed);
		report.put("would_import", toImport.size());
		report.put("excluded_derivatives", excluded);
		var tags = report.putArray("pipeline_tags");
		props.pipelineTags().forEach(tags::add);
		if (ctx.dryRun()) {
			ctx.dryRunReport(CanonicalJson.toCanonicalString(report));
			return;
		}
		importRepos(ctx, toImport, failedOrgs, excluded);
	}

	// ------------------------------------------------------------------ real import

	private void importRepos(SyncContext ctx, List<Listed> repos, Set<String> failedOrgs, int excluded) {
		Instant now = clock.instant();
		UUID openRouter = sources.requireId("openrouter");
		ctx.total(repos.size() + excluded);
		for (int i = 0; i < excluded; i++) {
			ctx.processed(WriteOutcome.NONE);   // derivatives: excluded by policy (counted, not stored)
		}
		Set<UUID> seenVariants = new HashSet<>();
		Map<String, UUID> modelOfRepo = new LinkedHashMap<>();
		int failures = failedOrgs.size();
		ctx.phase("storing repos");
		for (Listed l : repos) {
			ctx.throwIfCancelled();
			try {
				ctx.processed(tx.execute(s -> store(ctx, l, openRouter, now, seenVariants, modelOfRepo)));
			}
			catch (RuntimeException e) {
				ctx.failed(l.repo().repoId(), "REPO_STORE_FAILED", null, e.getClass().getSimpleName() + ": could not store this repo");
				failures++;
			}
		}
		ctx.phase("linking lineage (finetune / merge)");
		for (Listed l : repos) {
			UUID child = modelOfRepo.get(l.repo().repoId());
			if (child == null) {
				continue;
			}
			for (BaseModelRef ref : l.repo().baseModels()) {
				if (ref.relation() == Relation.QUANTIZED || ref.relation() == Relation.ADAPTER) {
					continue;
				}
				identity.modelForRepoReference(ctx.sourceId(), ref.repoId()).ifPresent(parent -> catalogue.ensureLineage(
						child, parent, relationWord(ref.relation()),
						ref.relation() == Relation.UNSPECIFIED ? "hf_card_data_base_model" : "hf_base_model_tag", ctx.sourceId()));
			}
		}
		ctx.phase("looking for possible duplicates (owner review)");
		candidates.detectSimilarNames();
		if (failures == 0) {
			ctx.phase("marking repos not seen");
			for (String org : props.organizations()) {
				catalogue.markUnseenVariants(VARIANT_PREFIX + org.toLowerCase(Locale.ROOT) + "/", seenVariants);
			}
		}
		else {
			ctx.warning(null, "NOT_SEEN_MARKING_SKIPPED", null, failures + " problem(s), so no repos were marked 'not seen'");
		}
	}

	private WriteOutcome store(SyncContext ctx, Listed l, UUID openRouter, Instant now, Set<UUID> seenVariants,
			Map<String, UUID> modelOfRepo) {
		HfRepo r = l.repo();
		StoredRecord rec = records.upsert(new SourceRecordInput(ctx.sourceId(), RECORD_TYPE, r.repoId(),
				client.repoApiUrl(r.repoId()), l.json(), now, r.lastModified(), HuggingFaceNormalizer.NORMALIZATION_VERSION,
				ctx.runId()));

		Upserted org = catalogue.ensureOrganization(identityProps.organizationSlugForHfAuthor(r.author()));
		catalogue.ensureExternalId(ctx.sourceId(), "hf_author", r.author(), new Target(TargetKind.ORGANIZATION, org.id()),
				"source_native", now);

		IdentityResolver.Resolution res = identity.forHuggingFace(ctx.sourceId(), openRouter, r.repoId());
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

		Upserted variant = catalogue.upsertHfVariant(modelId, VARIANT_PREFIX + r.repoId().toLowerCase(Locale.ROOT), r.repoId(),
				new HfVariantData(l.json().path("safetensors").isObject() ? "safetensors" : null, r.parameterCount(),
						r.licenseValue(), r.licenseName(), r.licenseLink(), r.licenseOrigin(), r.gatedMode(), r.sha(),
						r.pipelineTag(), r.libraryName(), jsonArray(r.languages()), jsonArray(r.tags()), r.createdAt(),
						r.lastModified()), now);
		seenVariants.add(variant.id());
		var link = catalogue.ensureExternalId(ctx.sourceId(), "hf_repo_id", r.repoId(),
				new Target(TargetKind.MODEL_VARIANT, variant.id()), res.matchMethod(), now);
		records.linkExternalId(rec.id(), link.id());

		boolean claimsChanged = writeClaims(ctx, l.json(), r, variant.id(), rec.id(), now);
		var modalities = catalogue.replaceModalities(modelId, "hf_pipeline_tag_mapping", HuggingFaceNormalizer.modalities(r.pipelineTag()));

		if (created || variant.created()) {
			return WriteOutcome.INSERTED;
		}
		return changed || variant.changed() || claimsChanged || modalities.changed() || rec.outcome() == WriteOutcome.UPDATED
				? WriteOutcome.UPDATED : WriteOutcome.UNCHANGED;
	}

	private boolean writeClaims(SyncContext ctx, JsonNode json, HfRepo r, UUID variantId, UUID recordId, Instant now) {
		Subject subject = new Subject(SubjectType.MODEL_VARIANT, variantId);
		boolean changed = false;
		// License: one claim, with the place it was actually read from.
		String licensePath = "hf_tag".equals(r.licenseOrigin()) ? "$.tags[license:*]" : "$.cardData.license";
		changed |= isChange(claims.write(new Claim(subject, "license", r.licenseValue() == null ? null
				: JsonNodeFactory.instance.stringNode(r.licenseValue()), ctx.sourceId(), recordId, licensePath, now)));
		for (Map.Entry<String, String> f : CLAIM_PATHS.entrySet()) {
			changed |= isChange(claims.write(new Claim(subject, f.getKey(), stated(json.at("/" + f.getValue().replace('.', '/'))),
					ctx.sourceId(), recordId, "$." + f.getValue(), now)));
		}
		return changed;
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
