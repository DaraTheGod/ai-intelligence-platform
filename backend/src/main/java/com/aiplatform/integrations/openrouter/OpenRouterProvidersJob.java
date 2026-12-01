package com.aiplatform.integrations.openrouter;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.aiplatform.catalogue.CatalogueWriteRepository;
import com.aiplatform.catalogue.CatalogueWriteRepository.ProviderData;
import com.aiplatform.catalogue.CatalogueWriteRepository.Target;
import com.aiplatform.catalogue.CatalogueWriteRepository.TargetKind;
import com.aiplatform.catalogue.CatalogueWriteRepository.Upserted;
import com.aiplatform.common.json.CanonicalJson;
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

/**
 * Job "openrouter / providers": one anonymous GET /providers, then each provider is stored
 * (raw record + provider row + identifiers + claims) in its own transaction.
 */
@Component
public class OpenRouterProvidersJob implements SyncJob {

	static final Map<String, String> CLAIM_FIELDS = Map.of(
			"name", "name", "privacy_policy_url", "privacy_policy_url", "terms_of_service_url", "terms_of_service_url",
			"status_page_url", "status_page_url", "headquarters", "headquarters", "datacenters", "datacenters");

	private final OpenRouterClient client;
	private final SourceRecordWriter records;
	private final CatalogueWriteRepository catalogue;
	private final ClaimWriter claims;
	private final TransactionTemplate tx;
	private final Clock clock;

	public OpenRouterProvidersJob(OpenRouterClient client, SourceRecordWriter records, CatalogueWriteRepository catalogue,
			ClaimWriter claims, TransactionTemplate tx, Clock clock) {
		this.client = client;
		this.records = records;
		this.catalogue = catalogue;
		this.claims = claims;
		this.tx = tx;
		this.clock = clock;
	}

	@Override
	public String sourceKey() {
		return "openrouter";
	}

	@Override
	public String jobType() {
		return "providers";
	}

	@Override
	public void run(SyncContext ctx) {
		ctx.phase("fetching");
		List<JsonNode> providers = client.listProviders();
		Instant now = clock.instant();
		ctx.total(providers.size());
		ctx.phase(ctx.dryRun() ? "dry run: comparing" : "storing");

		List<UUID> seen = new ArrayList<>();
		Map<String, Integer> preview = new LinkedHashMap<>();
		int failures = 0;
		for (JsonNode p : providers) {
			ctx.throwIfCancelled();
			String slug = OpenRouterNormalizer.text(p, "slug");
			if (slug == null || !slug.matches("^[a-z0-9][a-z0-9._-]*$")) {
				ctx.failed(slug, "INVALID_PROVIDER_SLUG", null, "Provider without a usable slug");
				failures++;
				continue;
			}
			if (ctx.dryRun()) {
				WriteOutcome o = records.preview(ctx.sourceId(), "openrouter_provider", slug, p);
				preview.merge(o.name().toLowerCase(), 1, Integer::sum);
				ctx.processed(o);
				continue;
			}
			try {
				ctx.processed(tx.execute(status -> store(ctx, p, slug, now, seen)));
			}
			catch (RuntimeException e) {
				ctx.failed(slug, "PROVIDER_STORE_FAILED", null, e.getClass().getSimpleName() + ": could not store provider");
				failures++;
			}
		}
		if (ctx.dryRun()) {
			var report = tools.jackson.databind.node.JsonNodeFactory.instance.objectNode();
			report.put("providers", providers.size());
			var outcomes = report.putObject("outcomes");
			preview.forEach(outcomes::put);
			ctx.dryRunReport(CanonicalJson.toCanonicalString(report));
			return;
		}
		if (failures == 0) {
			ctx.phase("marking providers not seen");
			catalogue.markUnseenProviders(seen);
		}
		else {
			ctx.warning(null, "NOT_SEEN_MARKING_SKIPPED", null, "Some providers failed, so none were marked 'not seen' in this run");
		}
	}

	private WriteOutcome store(SyncContext ctx, JsonNode p, String slug, Instant now, List<UUID> seen) {
		StoredRecord rec = records.upsert(new SourceRecordInput(ctx.sourceId(), "openrouter_provider", slug,
				client.urlOf(OpenRouterClient.PROVIDERS_PATH), p, now, null, OpenRouterNormalizer.NORMALIZATION_VERSION, ctx.runId()));
		String name = OpenRouterNormalizer.text(p, "name");
		JsonNode dc = p.path("datacenters");
		Upserted provider = catalogue.upsertProvider(new ProviderData(slug, name != null ? name : slug,
				"hosted_api",   // OpenRouter's providers are inference services reached over an API
				OpenRouterNormalizer.text(p, "privacy_policy_url"), OpenRouterNormalizer.text(p, "terms_of_service_url"),
				OpenRouterNormalizer.text(p, "status_page_url"), OpenRouterNormalizer.text(p, "headquarters"),
				dc.isArray() ? CanonicalJson.toCanonicalString(dc) : null), now);
		seen.add(provider.id());
		Target target = new Target(TargetKind.PROVIDER, provider.id());
		var slugLink = catalogue.ensureExternalId(ctx.sourceId(), "openrouter_provider_slug", slug, target, "source_native", now);
		if (name != null) {
			// Endpoints name their provider by display name, so this identifier is used to match them (slice 5).
			var nameLink = catalogue.ensureExternalId(ctx.sourceId(), "openrouter_provider_name", name, target, "source_native", now);
			if (nameLink.conflict()) {
				ctx.warning(slug, "PROVIDER_NAME_CONFLICT", null, "Provider name '" + name + "' already belongs to another provider");
			}
		}
		records.linkExternalId(rec.id(), slugLink.id());
		boolean claimChanged = false;
		for (Map.Entry<String, String> f : CLAIM_FIELDS.entrySet()) {
			WriteOutcome o = claims.write(new Claim(new Subject(SubjectType.PROVIDER, provider.id()), f.getKey(),
					OpenRouterModelsJob.stated(p.path(f.getValue())), ctx.sourceId(), rec.id(), "$." + f.getValue(), now));
			claimChanged |= o != WriteOutcome.UNCHANGED && o != WriteOutcome.NONE;
		}
		if (provider.created()) {
			return WriteOutcome.INSERTED;
		}
		return rec.outcome() == WriteOutcome.UPDATED || provider.changed() || claimChanged ? WriteOutcome.UPDATED : WriteOutcome.UNCHANGED;
	}
}
