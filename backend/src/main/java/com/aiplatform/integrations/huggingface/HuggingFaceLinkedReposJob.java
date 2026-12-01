package com.aiplatform.integrations.huggingface;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

import com.aiplatform.common.http.ExternalCallException;
import com.aiplatform.common.json.CanonicalJson;
import com.aiplatform.identity.CandidateService;
import com.aiplatform.identity.IdentityProperties;
import com.aiplatform.integrations.huggingface.HuggingFaceNormalizer.HfRepo;
import com.aiplatform.sources.SourceRecordWriter;
import com.aiplatform.sources.SourceRepository;
import com.aiplatform.sources.SyncContext;
import com.aiplatform.sources.SyncExceptions;
import com.aiplatform.sources.SyncJob;
import com.aiplatform.sources.WriteOutcome;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Job "huggingface / linked-repos": Hugging Face repos that OpenRouter models EXPLICITLY name
 * ({@code hugging_face_id}) but whose author is NOT on the creator allow-list (allow-listed authors are covered by
 * the "models" job). One {@code GET /models/{repo}} per repo; repos fetched in the last 24 h are skipped unless forced.
 * <p>
 * The dry run also lists <b>creator name pairs</b> that differ between the two sources (e.g. OpenRouter "liquid" vs
 * Hugging Face "LiquidAI"). They are only treated as the same organization if the owner approves an alias (P-12 rule 5).
 * Real import: only with {@code app.sources.huggingface.import-approved=true}.
 */
@Component
public class HuggingFaceLinkedReposJob implements SyncJob {

	static final Duration STALE_AFTER = Duration.ofHours(24);

	private final HuggingFaceClient client;
	private final HuggingFaceProperties props;
	private final HuggingFaceRepoImporter importer;
	private final CandidateService candidates;
	private final IdentityProperties identityProps;
	private final SourceRepository sources;
	private final TransactionTemplate tx;
	private final JdbcClient jdbc;
	private final Clock clock;

	public HuggingFaceLinkedReposJob(HuggingFaceClient client, HuggingFaceProperties props, HuggingFaceRepoImporter importer,
			CandidateService candidates, IdentityProperties identityProps, SourceRepository sources, TransactionTemplate tx,
			JdbcClient jdbc, Clock clock) {
		this.client = client;
		this.props = props;
		this.importer = importer;
		this.candidates = candidates;
		this.identityProps = identityProps;
		this.sources = sources;
		this.tx = tx;
		this.jdbc = jdbc;
		this.clock = clock;
	}

	@Override
	public String sourceKey() {
		return "huggingface";
	}

	@Override
	public String jobType() {
		return "linked-repos";
	}

	@Override
	public void run(SyncContext ctx) {
		if (!ctx.dryRun() && !props.importApproved()) {
			throw new SyncExceptions.SyncPreconditionException("Hugging Face import needs the owner's approval of the "
					+ "dry-run counts first; start the approved run with app.sources.huggingface.import-approved=true");
		}
		UUID openRouter = sources.requireId("openrouter");
		Instant now = clock.instant();
		Set<String> allowList = new HashSet<>();
		props.organizations().forEach(o -> allowList.add(o.toLowerCase(Locale.ROOT)));

		ctx.phase("selecting repos named by OpenRouter models");
		List<String> named = jdbc.sql("""
				SELECT DISTINCT c.value #>> '{}' AS repo FROM field_claims c
				WHERE c.source_id = ? AND c.field_key = 'hugging_face_id' AND c.superseded_at IS NULL
				ORDER BY 1""").param(openRouter).query(String.class).list();
		List<String> due = new ArrayList<>();
		int coveredByAllowList = 0;
		int fresh = 0;
		for (String repo : named) {
			int slash = repo.indexOf('/');
			if (slash <= 0) {
				ctx.warning(repo, "INVALID_REPO_REFERENCE", null, "OpenRouter names a Hugging Face repo that is not 'author/name'");
				continue;
			}
			if (allowList.contains(repo.substring(0, slash).toLowerCase(Locale.ROOT))) {
				coveredByAllowList++;
			}
			else if (!ctx.forced() && fetchedRecently(ctx.sourceId(), repo, now)) {
				fresh++;
			}
			else {
				due.add(repo);
			}
		}
		ctx.total(due.size());

		ObjectNode report = JsonNodeFactory.instance.objectNode();
		report.put("named_by_openrouter", named.size());
		report.put("covered_by_allow_list_job", coveredByAllowList);
		report.put("fresh_not_fetched", fresh);
		report.put("to_fetch", due.size());

		Map<String, Integer> licenses = new TreeMap<>();
		Map<String, Integer> identity = new TreeMap<>();
		List<String> notFound = new ArrayList<>();
		List<String> excludedDerivatives = new ArrayList<>();
		List<String> conflicts = new ArrayList<>();
		List<String> renamed = new ArrayList<>();
		List<HfRepo> stored = new ArrayList<>();
		Map<String, UUID> modelOfRepo = new LinkedHashMap<>();
		Set<UUID> seenVariants = new HashSet<>();
		ctx.phase((ctx.dryRun() ? "dry run: " : "") + "fetching " + due.size() + " named repos");
		for (String repoId : due) {
			ctx.throwIfCancelled();
			JsonNode json;
			try {
				json = client.getModel(repoId);
			}
			catch (ExternalCallException e) {
				if ("HTTP_NOT_FOUND".equals(e.errorCode())) {
					notFound.add(repoId);
					ctx.skipped(repoId, "REPO_NOT_FOUND", "OpenRouter names this repo, but Hugging Face returns 404 (renamed, private or deleted)");
				}
				else if (e.httpStatus() != null && (e.httpStatus() == 401 || e.httpStatus() == 403)) {
					ctx.skipped(repoId, "REPO_NOT_ACCESSIBLE", "Hugging Face refused anonymous access (HTTP " + e.httpStatus() + ")");
				}
				else {
					ctx.failed(repoId, e);
				}
				continue;
			}
			HfRepo repo;
			try {
				repo = HuggingFaceNormalizer.parse(json);
			}
			catch (IllegalArgumentException e) {
				ctx.failed(repoId, "INVALID_REPO", null, "Response has no usable repo id");
				continue;
			}
			if (repo.isExcludedDerivative()) {
				excludedDerivatives.add(repo.repoId());
				ctx.skipped(repo.repoId(), "EXCLUDED_DERIVATIVE", "Quantized/adapter repo: left for the Local AI Lab phase (P-11)");
				continue;
			}
			// Hugging Face redirects renamed repos and answers with the NEW id; OpenRouter may still use the old one.
			List<String> alsoKnownAs = repo.repoId().equalsIgnoreCase(repoId) ? List.of() : List.of(repoId);
			if (!alsoKnownAs.isEmpty()) {
				renamed.add(repoId + " -> " + repo.repoId());
				ctx.warning(repoId, "REPO_RENAMED", null, "OpenRouter names '" + repoId + "'; Hugging Face now calls it '"
						+ repo.repoId() + "'. Both names are linked to the same repo.");
			}
			licenses.merge(repo.licenseValue() == null ? "unknown" : repo.licenseValue(), 1, Integer::sum);
			if (ctx.dryRun()) {
				HuggingFaceRepoImporter.Preview p = importer.preview(ctx.sourceId(), openRouter, repo.repoId(), alsoKnownAs);
				identity.merge(p.name().toLowerCase(Locale.ROOT), 1, Integer::sum);
				if (p == HuggingFaceRepoImporter.Preview.CONFLICT_REVIEW) {
					conflicts.add(repo.repoId());
				}
				ctx.processed(WriteOutcome.NONE);
				continue;
			}
			try {
				HfRepo r = repo;
				ctx.processed(tx.execute(s -> importer.store(ctx, r, json, openRouter, now, seenVariants, modelOfRepo, alsoKnownAs)));
				stored.add(repo);
			}
			catch (RuntimeException e) {
				ctx.failed(repo.repoId(), "REPO_STORE_FAILED", null, e.getClass().getSimpleName() + ": could not store this repo");
			}
		}

		if (ctx.dryRun()) {
			ObjectNode lic = report.putObject("licenses");
			licenses.forEach(lic::put);
			ObjectNode id = report.putObject("identity_preview");
			identity.forEach(id::put);
			var nf = report.putArray("not_found");
			notFound.forEach(nf::add);
			var ex = report.putArray("excluded_derivatives");
			excludedDerivatives.forEach(ex::add);
			var cf = report.putArray("conflicts_for_review");
			conflicts.forEach(cf::add);
			var rn = report.putArray("renamed_repos");
			renamed.forEach(rn::add);
			report.set("organization_name_pairs", organizationPairs(openRouter));
			ctx.dryRunReport(CanonicalJson.toCanonicalString(report));
			return;
		}
		ctx.phase("linking lineage (finetune / merge)");
		importer.linkLineage(ctx.sourceId(), stored, modelOfRepo);
		ctx.phase("looking for possible duplicates (owner review)");
		candidates.detectSimilarNames();
	}

	private boolean fetchedRecently(UUID huggingFace, String repoId, Instant now) {
		return jdbc.sql("""
				SELECT retrieved_at FROM source_records WHERE source_id = ? AND record_type = 'hf_model' AND external_id_normalized = ?""")
			.params(huggingFace, SourceRecordWriter.normalize(repoId)).query(OffsetDateTime.class).optional()
			.map(t -> t.toInstant().isAfter(now.minus(STALE_AFTER))).orElse(false);
	}

	/**
	 * Creator names that differ between OpenRouter (model's organization) and Hugging Face (repo author) for the same
	 * explicitly linked model, e.g. "liquid" vs "LiquidAI". Each needs an owner decision (alias or not).
	 */
	private JsonNode organizationPairs(UUID openRouter) {
		record Pair(String openRouterOrg, String hfAuthor, int models) {
		}
		List<Pair> pairs = jdbc.sql("""
				SELECT o.slug AS or_org, split_part(c.value #>> '{}', '/', 1) AS hf_author, count(*) AS n
				FROM field_claims c JOIN models m ON m.id = c.model_id JOIN organizations o ON o.id = m.creator_organization_id
				WHERE c.source_id = ? AND c.field_key = 'hugging_face_id' AND c.superseded_at IS NULL
				GROUP BY 1, 2 ORDER BY 3 DESC, 1""")
			.param(openRouter)
			.query((rs, n) -> new Pair(rs.getString("or_org"), rs.getString("hf_author"), rs.getInt("n"))).list();
		var arr = JsonNodeFactory.instance.arrayNode();
		for (Pair p : pairs) {
			if (!identityProps.organizationSlugForHfAuthor(p.hfAuthor()).equals(p.openRouterOrg())) {
				ObjectNode o = arr.addObject();
				o.put("openrouter_organization", p.openRouterOrg());
				o.put("huggingface_author", p.hfAuthor());
				o.put("linked_models", p.models());
			}
		}
		return arr;
	}
}
