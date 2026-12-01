package com.aiplatform.integrations.huggingface;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.aiplatform.common.http.ExternalCallException;
import com.aiplatform.common.json.CanonicalJson;
import com.aiplatform.integrations.huggingface.HuggingFaceNormalizer.HfRepo;
import com.aiplatform.sources.SyncContext;
import com.aiplatform.sources.SyncExceptions;
import com.aiplatform.sources.SyncJob;
import com.aiplatform.sources.WriteOutcome;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Job "huggingface / models": repos from the approved creator allow-list and pipeline tags (P-11).
 * <p>
 * <b>Slice 6 supports DRY RUN ONLY.</b> The owner must approve the dry-run counts before any import
 * (DECISIONS #29), and storing Hugging Face models needs the identity rules of slice 7 (P-12) so that no
 * duplicate models can appear. A non-dry run is refused until then.
 */
@Component
public class HuggingFaceModelsJob implements SyncJob {

	private final HuggingFaceClient client;
	private final HuggingFaceProperties props;

	public HuggingFaceModelsJob(HuggingFaceClient client, HuggingFaceProperties props) {
		this.client = client;
		this.props = props;
	}

	@Override
	public String sourceKey() {
		return "huggingface";
	}

	@Override
	public String jobType() {
		return "models";
	}

	@Override
	public void run(SyncContext ctx) {
		if (!ctx.dryRun()) {
			throw new SyncExceptions.SyncPreconditionException("Hugging Face import is not enabled yet: use a dry run; "
					+ "import needs the identity rules (slice 7) and the owner's approval of the dry-run counts");
		}
		ctx.total(props.organizations().size() * props.pipelineTags().size());
		ObjectNode report = JsonNodeFactory.instance.objectNode();
		ObjectNode perOrg = report.putObject("organizations");
		int wouldImport = 0;
		int excluded = 0;
		int listed = 0;
		for (String org : props.organizations()) {
			ObjectNode o = perOrg.putObject(org);
			int orgListed = 0;
			int orgImport = 0;
			int orgExcluded = 0;
			Map<String, Integer> licenses = new LinkedHashMap<>();
			for (String tag : props.pipelineTags()) {
				ctx.throwIfCancelled();
				ctx.phase("dry run: listing " + org + " / " + tag);
				List<JsonNode> repos;
				try {
					repos = client.listModels(org, tag);
				}
				catch (ExternalCallException e) {
					ctx.failed(org + "/" + tag, e);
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
						}
					}
					catch (IllegalArgumentException e) {
						ctx.warning(null, "INVALID_REPO", null, "A repo without a usable id was ignored (" + org + ")");
					}
				}
				ctx.processed(WriteOutcome.NONE);
			}
			o.put("listed", orgListed);
			o.put("would_import", orgImport);
			o.put("excluded_derivatives", orgExcluded);
			ObjectNode lic = o.putObject("licenses");
			licenses.forEach(lic::put);
			if (orgListed == 0) {
				ctx.warning(org, "ORGANIZATION_HAS_NO_MATCHING_REPOS", null,
						"No repos found for this organization and the approved pipeline tags (wrong name, or none match)");
			}
			listed += orgListed;
			wouldImport += orgImport;
			excluded += orgExcluded;
		}
		report.put("listed", listed);
		report.put("would_import", wouldImport);
		report.put("excluded_derivatives", excluded);
		var tags = report.putArray("pipeline_tags");
		props.pipelineTags().forEach(tags::add);
		ctx.dryRunReport(CanonicalJson.toCanonicalString(report));
	}
}
