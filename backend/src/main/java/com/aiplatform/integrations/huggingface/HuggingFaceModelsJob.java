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
import java.util.TreeMap;
import java.util.UUID;

import com.aiplatform.catalogue.CatalogueWriteRepository;
import com.aiplatform.common.http.ExternalCallException;
import com.aiplatform.common.json.CanonicalJson;
import com.aiplatform.identity.CandidateService;
import com.aiplatform.integrations.huggingface.HuggingFaceNormalizer.HfRepo;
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
 *   <li><b>Dry run</b>: per organization: listed / would import / excluded derivatives / licenses, plus an
 *       <b>identity preview</b> (how each repo would be placed by the P-12 rules). Writes nothing.</li>
 *   <li><b>Real import</b>: only with {@code app.sources.huggingface.import-approved=true}, i.e. for the run the owner
 *       approved after reviewing the dry run (DECISIONS #29). Storage: {@link HuggingFaceRepoImporter}.</li>
 * </ul>
 */
@Component
public class HuggingFaceModelsJob implements SyncJob {

	private final HuggingFaceClient client;
	private final HuggingFaceProperties props;
	private final HuggingFaceRepoImporter importer;
	private final CatalogueWriteRepository catalogue;
	private final CandidateService candidates;
	private final SourceRepository sources;
	private final TransactionTemplate tx;
	private final Clock clock;

	public HuggingFaceModelsJob(HuggingFaceClient client, HuggingFaceProperties props, HuggingFaceRepoImporter importer,
			CatalogueWriteRepository catalogue, CandidateService candidates, SourceRepository sources,
			TransactionTemplate tx, Clock clock) {
		this.client = client;
		this.props = props;
		this.importer = importer;
		this.catalogue = catalogue;
		this.candidates = candidates;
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
		UUID openRouter = sources.requireId("openrouter");
		ctx.total(props.organizations().size() * props.pipelineTags().size());
		ObjectNode report = JsonNodeFactory.instance.objectNode();
		ObjectNode perOrg = report.putObject("organizations");
		Map<String, Integer> identityTotals = new TreeMap<>();
		List<String> conflicts = new ArrayList<>();
		List<String> matchedToOpenRouter = new ArrayList<>();
		List<Listed> toImport = new ArrayList<>();
		Set<String> failedOrgs = new HashSet<>();
		int excluded = 0;
		int listed = 0;
		for (String org : props.organizations()) {
			int orgListed = 0;
			int orgExcluded = 0;
			int orgImport = 0;
			Map<String, Integer> licenses = new TreeMap<>();
			Map<String, Integer> identityPreview = new TreeMap<>();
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
							continue;
						}
						orgImport++;
						licenses.merge(repo.licenseValue() == null ? "unknown" : repo.licenseValue(), 1, Integer::sum);
						toImport.add(new Listed(org, repo, r));
						if (ctx.dryRun()) {
							HuggingFaceRepoImporter.Preview p = importer.preview(ctx.sourceId(), openRouter, repo.repoId());
							identityPreview.merge(p.name().toLowerCase(Locale.ROOT), 1, Integer::sum);
							identityTotals.merge(p.name().toLowerCase(Locale.ROOT), 1, Integer::sum);
							if (p == HuggingFaceRepoImporter.Preview.CONFLICT_REVIEW) {
								conflicts.add(repo.repoId());
							}
							else if (p == HuggingFaceRepoImporter.Preview.EXPLICIT_REFERENCE || p == HuggingFaceRepoImporter.Preview.EXACT_SLUG) {
								matchedToOpenRouter.add(repo.repoId() + " (" + p.name().toLowerCase(Locale.ROOT) + ")");
							}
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
			if (ctx.dryRun()) {
				ObjectNode id = o.putObject("identity_preview");
				identityPreview.forEach(id::put);
			}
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
			ObjectNode id = report.putObject("identity_preview");
			identityTotals.forEach(id::put);
			var conflictList = report.putArray("conflicts_for_review");
			conflicts.forEach(conflictList::add);
			var matched = report.putArray("matched_to_openrouter_models");
			matchedToOpenRouter.forEach(matched::add);
			ctx.dryRunReport(CanonicalJson.toCanonicalString(report));
			return;
		}
		importRepos(ctx, toImport, failedOrgs, excluded, openRouter);
	}

	private void importRepos(SyncContext ctx, List<Listed> repos, Set<String> failedOrgs, int excluded, UUID openRouter) {
		Instant now = clock.instant();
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
				ctx.processed(tx.execute(s -> importer.store(ctx, l.repo(), l.json(), openRouter, now, seenVariants, modelOfRepo)));
			}
			catch (RuntimeException e) {
				ctx.failed(l.repo().repoId(), "REPO_STORE_FAILED", null, e.getClass().getSimpleName() + ": could not store this repo");
				failures++;
			}
		}
		ctx.phase("linking lineage (finetune / merge)");
		importer.linkLineage(ctx.sourceId(), repos.stream().map(Listed::repo).toList(), modelOfRepo);
		ctx.phase("looking for possible duplicates (owner review)");
		candidates.detectSimilarNames();
		if (failures == 0) {
			ctx.phase("marking repos not seen");
			for (String org : props.organizations()) {
				catalogue.markUnseenVariants(HuggingFaceRepoImporter.VARIANT_PREFIX + org.toLowerCase(Locale.ROOT) + "/", seenVariants);
			}
		}
		else {
			ctx.warning(null, "NOT_SEEN_MARKING_SKIPPED", null, failures + " problem(s), so no repos were marked 'not seen'");
		}
	}
}
