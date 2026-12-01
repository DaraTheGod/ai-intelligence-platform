package com.aiplatform.integrations.huggingface;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;

import com.aiplatform.catalogue.CatalogueWriteRepository;
import com.aiplatform.common.http.ExternalCallException;
import com.aiplatform.common.json.CanonicalJson;
import com.aiplatform.identity.CandidateService;
import com.aiplatform.identity.IdentityProperties;
import com.aiplatform.integrations.huggingface.HuggingFaceNormalizer.HfRepo;
import com.aiplatform.sources.SourceRepository;
import com.aiplatform.sources.SyncContext;
import com.aiplatform.sources.SyncExceptions;
import com.aiplatform.sources.SyncJob;
import com.aiplatform.sources.WriteOutcome;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Job "huggingface / models": finds Hugging Face repos and imports the selected ones. Every step is a rule that is
 * re-applied on each run, so coverage grows by itself (DECISIONS #54, #56):
 * <ol>
 *   <li><b>List</b> the seed creators ({@code organizations}) for the approved pipeline tags (P-11).</li>
 *   <li><b>Fetch</b> every repo an OpenRouter model names ({@code hugging_face_id}) that the listing did not return,
 *       whatever its creator or pipeline tag. A renamed repo answers with its new id; the old name is kept as
 *       "also known as", so OpenRouter's explicit reference still applies (G2, G3).</li>
 *   <li><b>Discover</b> creators: every creator of an OpenRouter-linked repo is listed too.</li>
 *   <li><b>Select</b> (D-2, DECISIONS #48): ≥ {@code min-downloads} in the last 30 days, OR linked by OpenRouter, OR an
 *       always-include creator, OR already imported (so repos never drop in and out). Quantized/adapter/GGUF repos
 *       are excluded (P-11) unless OpenRouter links them (G4, DECISIONS #57).</li>
 * </ol>
 * <b>Dry run</b> reports all of this and writes nothing. <b>Real import</b> only with
 * {@code app.sources.huggingface.import-approved=true} (DECISIONS #29). Storage: {@link HuggingFaceRepoImporter}.
 */
@Component
public class HuggingFaceModelsJob implements SyncJob {

	static final String LINKED = "openrouter_linked";
	static final String ALREADY_IMPORTED = "already_imported";
	static final String DOWNLOADS = "downloads_threshold";
	static final String ALWAYS_INCLUDE = "always_include_creator";

	private final HuggingFaceClient client;
	private final HuggingFaceProperties props;
	private final HuggingFaceRepoImporter importer;
	private final CatalogueWriteRepository catalogue;
	private final CandidateService candidates;
	private final IdentityProperties identityProps;
	private final SourceRepository sources;
	private final TransactionTemplate tx;
	private final Clock clock;
	private final JdbcClient jdbc;

	public HuggingFaceModelsJob(HuggingFaceClient client, HuggingFaceProperties props, HuggingFaceRepoImporter importer,
			CatalogueWriteRepository catalogue, CandidateService candidates, IdentityProperties identityProps,
			SourceRepository sources, TransactionTemplate tx, Clock clock, JdbcClient jdbc) {
		this.client = client;
		this.props = props;
		this.importer = importer;
		this.catalogue = catalogue;
		this.candidates = candidates;
		this.identityProps = identityProps;
		this.sources = sources;
		this.tx = tx;
		this.clock = clock;
		this.jdbc = jdbc;
	}

	@Override
	public String sourceKey() {
		return "huggingface";
	}

	@Override
	public String jobType() {
		return "models";
	}

	/** One repo this run knows about (from a listing, or fetched by id). Kept in memory only. */
	static final class Candidate {
		HfRepo repo;
		JsonNode json;
		boolean listed;
		final Set<String> alsoKnownAs = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
		final List<String> reasons = new ArrayList<>();

		Candidate(HfRepo repo, JsonNode json, boolean listed) {
			this.repo = repo;
			this.json = json;
			this.listed = listed;
		}
	}

	/** Everything one run collects. */
	private static final class State {
		final Map<String, Candidate> byId = new TreeMap<>();          // lowercase repo id → candidate (sorted = stable order)
		final Set<String> listedOrgs = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
		final Set<String> failedOrgs = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
		final List<String> discovered = new ArrayList<>();
		final List<String> renamed = new ArrayList<>();
		final List<String> notFound = new ArrayList<>();
		final List<String> notAccessible = new ArrayList<>();
		final ObjectNode perOrg = JsonNodeFactory.instance.objectNode();
		int fetched;
		int failures;
	}

	@Override
	public void run(SyncContext ctx) {
		if (!ctx.dryRun() && !props.importApproved()) {
			throw new SyncExceptions.SyncPreconditionException("Hugging Face import needs the owner's approval of the "
					+ "dry-run counts first; run a dry run, then start the approved run with app.sources.huggingface.import-approved=true");
		}
		UUID openRouter = sources.requireId("openrouter");
		Map<String, String> named = namedByOpenRouter(ctx, openRouter);
		Set<String> imported = importedRepoIds(ctx.sourceId());
		State st = new State();

		for (String org : props.organizations()) {
			listOrganization(ctx, st, org);
		}
		fetchNamedRepos(ctx, st, named);
		if (props.discoverLinkedCreators()) {
			Set<String> authors = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
			st.byId.values().stream().filter(c -> isLinked(c, named)).forEach(c -> authors.add(c.repo.author()));
			for (String author : authors) {
				if (!st.listedOrgs.contains(author)) {
					st.discovered.add(author);
					listOrganization(ctx, st, author);
				}
			}
		}

		List<Candidate> selected = new ArrayList<>();
		int excludedDerivatives = 0;
		int notSelected = 0;
		for (Map.Entry<String, Candidate> e : st.byId.entrySet()) {
			Candidate c = e.getValue();
			select(c, e.getKey(), named, imported);
			if (!c.reasons.isEmpty()) {
				selected.add(c);
			}
			else if (c.repo.isExcludedDerivative()) {
				excludedDerivatives++;
			}
			else {
				notSelected++;
			}
		}

		ObjectNode report = report(st, named, selected, excludedDerivatives, notSelected);
		if (ctx.dryRun()) {
			previewIdentities(ctx, openRouter, selected, report);
			report.set("organization_name_pairs", organizationPairs(openRouter));
			ctx.dryRunReport(CanonicalJson.toCanonicalString(report));
			return;
		}
		importRepos(ctx, st, selected, openRouter);
	}

	/** D-2 selection rule. Records every reason that applies (a repo may qualify several ways, counted once). */
	void select(Candidate c, String key, Map<String, String> named, Set<String> imported) {
		boolean derivative = c.repo.isExcludedDerivative();
		if (isLinked(c, named)) {
			c.reasons.add(LINKED);
		}
		if (imported.contains(key) || c.alsoKnownAs.stream().anyMatch(a -> imported.contains(a.toLowerCase(Locale.ROOT)))) {
			c.reasons.add(ALREADY_IMPORTED);
		}
		if (!derivative) {
			Long d = c.repo.downloadsLast30Days();
			if (props.minDownloads() == 0 || (d != null && d >= props.minDownloads())) {
				c.reasons.add(DOWNLOADS);
			}
			if (props.alwaysIncludeOrganizations().stream().anyMatch(o -> o.equalsIgnoreCase(c.repo.author()))) {
				c.reasons.add(ALWAYS_INCLUDE);
			}
		}
	}

	private static boolean isLinked(Candidate c, Map<String, String> named) {
		return named.containsKey(c.repo.repoId().toLowerCase(Locale.ROOT))
				|| c.alsoKnownAs.stream().anyMatch(a -> named.containsKey(a.toLowerCase(Locale.ROOT)));
	}

	/** Lists one creator for every approved pipeline tag and adds its repos to the candidates. */
	private void listOrganization(SyncContext ctx, State st, String org) {
		st.listedOrgs.add(org);
		int listed = 0;
		int derivatives = 0;
		for (String tag : props.pipelineTags()) {
			ctx.throwIfCancelled();
			ctx.phase((ctx.dryRun() ? "dry run: " : "") + "listing " + org + " / " + tag);
			List<JsonNode> repos;
			try {
				repos = client.listModels(org, tag);
			}
			catch (ExternalCallException e) {
				ctx.failed(org + "/" + tag, e);
				st.failedOrgs.add(org);
				st.failures++;
				continue;
			}
			for (JsonNode json : repos) {
				HfRepo repo;
				try {
					repo = HuggingFaceNormalizer.parse(json);
				}
				catch (IllegalArgumentException e) {
					ctx.warning(null, "INVALID_REPO", null, "A repo without a usable id was ignored (" + org + ")");
					continue;
				}
				listed++;
				if (repo.isExcludedDerivative()) {
					derivatives++;
				}
				Candidate existing = st.byId.get(repo.repoId().toLowerCase(Locale.ROOT));
				if (existing == null) {
					st.byId.put(repo.repoId().toLowerCase(Locale.ROOT), new Candidate(repo, json, true));
				}
				else if (!existing.listed) {   // fetched earlier by id: the listing's record wins (same shape every run)
					existing.repo = repo;
					existing.json = json;
					existing.listed = true;
				}
			}
		}
		ObjectNode o = st.perOrg.putObject(org);
		o.put("listed", listed);
		o.put("excluded_derivatives", derivatives);
		if (listed == 0 && !st.failedOrgs.contains(org)) {
			ctx.warning(org, "ORGANIZATION_HAS_NO_MATCHING_REPOS", null,
					"No repos found for this organization and the approved pipeline tags (wrong name, or none match)");
		}
	}

	/** G2 + G3: every OpenRouter-named repo the listings did not return is fetched by id (renames are followed). */
	private void fetchNamedRepos(SyncContext ctx, State st, Map<String, String> named) {
		List<Map.Entry<String, String>> due = named.entrySet().stream().filter(e -> !st.byId.containsKey(e.getKey())).toList();
		ctx.phase((ctx.dryRun() ? "dry run: " : "") + "fetching " + due.size() + " repos named by OpenRouter");
		for (Map.Entry<String, String> e : due) {
			ctx.throwIfCancelled();
			String asNamed = e.getValue();
			JsonNode json;
			try {
				json = client.getModel(asNamed);
				st.fetched++;
			}
			catch (ExternalCallException ex) {
				if ("HTTP_NOT_FOUND".equals(ex.errorCode())) {
					st.notFound.add(asNamed);
					ctx.skipped(asNamed, "REPO_NOT_FOUND", "OpenRouter names this repo, but Hugging Face returns 404 (private or deleted)");
				}
				else if (ex.httpStatus() != null && (ex.httpStatus() == 401 || ex.httpStatus() == 403)) {
					st.notAccessible.add(asNamed);
					ctx.skipped(asNamed, "REPO_NOT_ACCESSIBLE", "Hugging Face refused anonymous access (HTTP " + ex.httpStatus() + ")");
				}
				else if ("INVALID_REPO_ID".equals(ex.errorCode())) {
					ctx.warning(asNamed, "INVALID_REPO_REFERENCE", null, "OpenRouter names a Hugging Face repo that is not 'author/name'");
				}
				else {
					ctx.failed(asNamed, ex);
					st.failures++;
				}
				continue;
			}
			HfRepo repo;
			try {
				repo = HuggingFaceNormalizer.parse(json);
			}
			catch (IllegalArgumentException ex) {
				ctx.failed(asNamed, "INVALID_REPO", null, "Response has no usable repo id");
				st.failures++;
				continue;
			}
			String key = repo.repoId().toLowerCase(Locale.ROOT);
			Candidate c = st.byId.computeIfAbsent(key, k -> new Candidate(repo, json, false));
			if (!key.equals(e.getKey())) {
				c.alsoKnownAs.add(asNamed);
				st.renamed.add(asNamed + " -> " + repo.repoId());
				ctx.warning(asNamed, "REPO_RENAMED", null, "OpenRouter names '" + asNamed + "'; Hugging Face now calls it '"
						+ repo.repoId() + "'. Both names are linked to the same repo.");
			}
		}
	}

	private ObjectNode report(State st, Map<String, String> named, List<Candidate> selected, int excludedDerivatives,
			int notSelected) {
		ObjectNode report = JsonNodeFactory.instance.objectNode();
		ObjectNode rule = report.putObject("selection_rule");
		rule.put("min_downloads_last_30_days", props.minDownloads());
		ArrayNode always = rule.putArray("always_include_organizations");
		props.alwaysIncludeOrganizations().forEach(always::add);
		rule.put("discover_linked_creators", props.discoverLinkedCreators());
		ArrayNode tags = report.putArray("pipeline_tags");
		props.pipelineTags().forEach(tags::add);

		for (Candidate c : st.byId.values()) {
			ObjectNode o = st.perOrg.has(c.repo.author()) ? (ObjectNode) st.perOrg.get(c.repo.author()) : null;
			if (o == null) {
				for (String org : st.listedOrgs) {
					if (org.equalsIgnoreCase(c.repo.author()) && st.perOrg.has(org)) {
						o = (ObjectNode) st.perOrg.get(org);
					}
				}
			}
			if (o != null && !c.reasons.isEmpty()) {
				o.put("selected", o.path("selected").asInt(0) + 1);
			}
		}
		report.set("organizations", st.perOrg);
		report.put("seed_organizations", props.organizations().size());
		ArrayNode disc = report.putArray("discovered_organizations");
		st.discovered.forEach(disc::add);
		report.put("named_by_openrouter", named.size());
		report.put("fetched_individually", st.fetched);
		ArrayNode rn = report.putArray("renamed_repos");
		st.renamed.forEach(rn::add);
		ArrayNode nf = report.putArray("not_found");
		st.notFound.forEach(nf::add);
		ArrayNode na = report.putArray("not_accessible");
		st.notAccessible.forEach(na::add);

		report.put("candidates", st.byId.size());
		report.put("selected", selected.size());
		Map<String, Integer> byReason = new TreeMap<>();
		Map<String, Integer> licenses = new TreeMap<>();
		int quantized = 0;
		for (Candidate c : selected) {
			c.reasons.forEach(r -> byReason.merge(r, 1, Integer::sum));
			licenses.merge(c.repo.licenseValue() == null ? "unknown" : c.repo.licenseValue(), 1, Integer::sum);
			if (c.repo.isQuantizedWeights()) {
				quantized++;
			}
		}
		ObjectNode reasons = report.putObject("selected_by_reason");
		byReason.forEach(reasons::put);
		report.put("selected_quantized_weights", quantized);
		ObjectNode lic = report.putObject("licenses");
		licenses.forEach(lic::put);
		report.put("excluded_derivatives", excludedDerivatives);
		report.put("not_selected", notSelected);
		return report;
	}

	/** Dry run: how the P-12 identity rules would place each selected repo. Read-only. */
	private void previewIdentities(SyncContext ctx, UUID openRouter, List<Candidate> selected, ObjectNode report) {
		ctx.total(selected.size());
		ctx.phase("dry run: identity preview of " + selected.size() + " selected repos");
		Map<String, Integer> totals = new TreeMap<>();
		ArrayNode conflicts = JsonNodeFactory.instance.arrayNode();
		ArrayNode rows = JsonNodeFactory.instance.arrayNode();
		for (Candidate c : selected) {
			ctx.throwIfCancelled();
			List<String> aka = List.copyOf(c.alsoKnownAs);
			HuggingFaceRepoImporter.Preview p = importer.preview(ctx.sourceId(), openRouter, c.repo.repoId(), aka);
			String name = p.name().toLowerCase(Locale.ROOT);
			totals.merge(name, 1, Integer::sum);
			if (p == HuggingFaceRepoImporter.Preview.CONFLICT_REVIEW) {
				conflicts.add(c.repo.repoId());
			}
			ObjectNode row = rows.addObject();
			row.put("repo", c.repo.repoId());
			ArrayNode rs = row.putArray("reasons");
			c.reasons.forEach(rs::add);
			row.put("identity", name);
			row.put("variant_type", HuggingFaceRepoImporter.variantType(c.repo));
			if (!aka.isEmpty()) {
				ArrayNode a = row.putArray("also_known_as");
				aka.forEach(a::add);
			}
			ctx.processed(WriteOutcome.NONE);
		}
		ObjectNode id = report.putObject("identity_preview");
		totals.forEach(id::put);
		report.set("conflicts_for_review", conflicts);
		report.set("selected_repos", rows);
	}

	private void importRepos(SyncContext ctx, State st, List<Candidate> selected, UUID openRouter) {
		Instant now = clock.instant();
		ctx.total(selected.size());
		Set<UUID> seenVariants = new HashSet<>();
		Map<String, UUID> modelOfRepo = new LinkedHashMap<>();
		List<HfRepo> stored = new ArrayList<>();
		int failures = st.failures;
		ctx.phase("storing " + selected.size() + " selected repos");
		for (Candidate c : selected) {
			ctx.throwIfCancelled();
			try {
				ctx.processed(tx.execute(s -> importer.store(ctx, c.repo, c.json, openRouter, now, seenVariants, modelOfRepo,
						List.copyOf(c.alsoKnownAs))));
				stored.add(c.repo);
			}
			catch (RuntimeException e) {
				ctx.failed(c.repo.repoId(), "REPO_STORE_FAILED", null, e.getClass().getSimpleName() + ": could not store this repo");
				failures++;
			}
		}
		ctx.phase("linking lineage (finetune / merge)");
		importer.linkLineage(ctx.sourceId(), stored, modelOfRepo);
		ctx.phase("looking for possible duplicates (owner review)");
		candidates.detectSimilarNames();
		if (failures == 0) {
			ctx.phase("marking repos not seen");
			for (String org : st.listedOrgs) {
				catalogue.markUnseenVariants(HuggingFaceRepoImporter.VARIANT_PREFIX + org.toLowerCase(Locale.ROOT) + "/", seenVariants);
			}
		}
		else {
			ctx.warning(null, "NOT_SEEN_MARKING_SKIPPED", null, failures + " problem(s), so no repos were marked 'not seen'");
		}
	}

	/** Current OpenRouter {@code hugging_face_id} references: lowercase id → id as OpenRouter writes it. */
	private Map<String, String> namedByOpenRouter(SyncContext ctx, UUID openRouter) {
		Map<String, String> out = new TreeMap<>();
		for (String repo : jdbc.sql("""
				SELECT DISTINCT c.value #>> '{}' FROM field_claims c
				WHERE c.source_id = ? AND c.field_key = 'hugging_face_id' AND c.superseded_at IS NULL
				ORDER BY 1""").param(openRouter).query(String.class).list()) {
			if (repo == null || repo.isBlank()) {
				continue;
			}
			if (repo.indexOf('/') <= 0) {
				ctx.warning(repo, "INVALID_REPO_REFERENCE", null, "OpenRouter names a Hugging Face repo that is not 'author/name'");
				continue;
			}
			out.putIfAbsent(repo.toLowerCase(Locale.ROOT), repo);
		}
		return out;
	}

	/** Lowercase repo ids (current and earlier names) already imported from Hugging Face. */
	private Set<String> importedRepoIds(UUID huggingFace) {
		return new LinkedHashSet<>(jdbc.sql("""
				SELECT external_id_normalized FROM external_ids WHERE source_id = ? AND id_type = 'hf_repo_id'""")
			.param(huggingFace).query(String.class).list());
	}

	/**
	 * Creator names that differ between OpenRouter (model's organization) and Hugging Face (repo author) for the same
	 * explicitly linked model, e.g. "liquid" vs "LiquidAI". They are NOT treated as the same organization unless a
	 * verified alias is configured (P-12 rule 5, DECISIONS #43).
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
		ArrayNode arr = JsonNodeFactory.instance.arrayNode();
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
