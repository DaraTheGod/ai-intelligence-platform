package com.aiplatform.integrations.openrouter;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

import com.aiplatform.catalogue.CatalogueWriteRepository;
import com.aiplatform.catalogue.CatalogueWriteRepository.EndpointData;
import com.aiplatform.catalogue.CatalogueWriteRepository.Target;
import com.aiplatform.catalogue.CatalogueWriteRepository.TargetKind;
import com.aiplatform.catalogue.CatalogueWriteRepository.Upserted;
import com.aiplatform.catalogue.PriceRepository;
import com.aiplatform.common.http.ExternalCallException;
import com.aiplatform.common.json.CanonicalJson;
import com.aiplatform.sources.SourceRecordWriter;
import com.aiplatform.sources.SourceRecordWriter.SourceRecordInput;
import com.aiplatform.sources.SourceRecordWriter.StoredRecord;
import com.aiplatform.sources.SyncContext;
import com.aiplatform.sources.SyncExceptions.SyncCancelledException;
import com.aiplatform.sources.SyncJob;
import com.aiplatform.sources.WriteOutcome;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Job "openrouter / endpoints": the per-provider endpoints and exact prices of each model.
 * <ol>
 *   <li>Candidates come from the stored OpenRouter model records (run "models" first). Each model's own
 *       {@code links.details} address is used; ids sharing one address (e.g. "x/y" and "x/y:free", verified
 *       2026-12-01) are fetched ONCE. Aliases ("~...") are skipped: they name a model fetched anyway.</li>
 *   <li>Only addresses never fetched, or fetched longer ago than {@code endpoints-stale-after}, are requested
 *       (unless forced). Requests are spaced by {@code endpoints-request-interval}.</li>
 *   <li>Per address, in one transaction: raw record (without volatile uptime/latency/throughput figures, which
 *       are not stored in Phase 1), endpoints, exact prices with history, and not-seen marking.</li>
 * </ol>
 */
@Component
public class OpenRouterEndpointsJob implements SyncJob {

	static final String RECORD_TYPE = "openrouter_model_endpoints";
	/** Live measurements: not stored in Phase 1 (terms question open) and they change every minute. */
	static final List<String> VOLATILE_PREFIXES = List.of("uptime_", "latency_", "throughput_", "perf_");

	private final OpenRouterClient client;
	private final OpenRouterProperties props;
	private final SourceRecordWriter records;
	private final CatalogueWriteRepository catalogue;
	private final PriceRepository prices;
	private final TransactionTemplate tx;
	private final JdbcClient jdbc;
	private final Clock clock;

	public OpenRouterEndpointsJob(OpenRouterClient client, OpenRouterProperties props, SourceRecordWriter records,
			CatalogueWriteRepository catalogue, PriceRepository prices, TransactionTemplate tx, JdbcClient jdbc, Clock clock) {
		this.client = client;
		this.props = props;
		this.records = records;
		this.catalogue = catalogue;
		this.prices = prices;
		this.tx = tx;
		this.jdbc = jdbc;
		this.clock = clock;
	}

	@Override
	public String sourceKey() {
		return "openrouter";
	}

	@Override
	public String jobType() {
		return "endpoints";
	}

	/** One endpoints address and the model it belongs to. */
	record Candidate(String detailsPath, UUID modelId, List<String> openRouterIds) {
	}

	@Override
	public void run(SyncContext ctx) {
		ctx.phase("selecting models");
		Instant now = clock.instant();
		Map<String, Candidate> candidates = candidates(ctx);
		List<Candidate> due = new ArrayList<>();
		int fresh = 0;
		for (Candidate c : candidates.values()) {
			if (ctx.forced() || needsFetch(ctx.sourceId(), c.detailsPath(), now)) {
				due.add(c);
			}
			else {
				fresh++;
			}
		}

		if (ctx.dryRun()) {
			ObjectNode report = JsonNodeFactory.instance.objectNode();
			report.put("addresses", candidates.size());
			report.put("would_fetch", due.size());
			report.put("fresh_not_fetched", fresh);
			report.put("estimated_seconds", due.size() * props.endpointsRequestInterval().toSeconds());
			ctx.dryRunReport(CanonicalJson.toCanonicalString(report));
			return;
		}

		ctx.total(candidates.size());
		for (int i = 0; i < fresh; i++) {
			ctx.processed(WriteOutcome.UNCHANGED);   // fetched recently: nothing to do
		}
		ctx.phase("fetching endpoints (" + due.size() + " of " + candidates.size() + " need refresh)");
		Map<String, Optional<UUID>> providerCache = new HashMap<>();
		Set<String> doneThisRun = new HashSet<>();   // an endpoint listed in several lists is processed only once per run
		boolean first = true;
		for (Candidate c : due) {
			ctx.throwIfCancelled();
			if (!first) {
				pause();
			}
			first = false;
			JsonNode body;
			try {
				body = client.getEndpoints(c.detailsPath());
			}
			catch (ExternalCallException e) {
				if ("HTTP_NOT_FOUND".equals(e.errorCode())) {
					ctx.skipped(c.detailsPath(), "ENDPOINTS_NOT_FOUND", "OpenRouter has no endpoint list at this address (404)");
				}
				else {
					ctx.failed(c.detailsPath(), e);
				}
				continue;
			}
			try {
				ctx.processed(tx.execute(status -> store(ctx, c, body, now, providerCache, doneThisRun)));
			}
			catch (RuntimeException e) {
				ctx.failed(c.detailsPath(), "ENDPOINTS_STORE_FAILED", null, e.getClass().getSimpleName() + ": could not store endpoints");
			}
		}
	}

	/** Distinct links.details addresses of stored, listed, non-alias OpenRouter models. */
	Map<String, Candidate> candidates(SyncContext ctx) {
		record Row(String externalId, String details, UUID modelId) {
		}
		List<Row> rows = jdbc.sql("""
				SELECT sr.external_id, sr.raw_payload -> 'links' ->> 'details' AS details,
				       COALESCE(m.merged_into_model_id, m.id) AS model_id
				FROM source_records sr
				JOIN external_ids x ON x.source_id = sr.source_id AND x.id_type = 'openrouter_model_id'
				                   AND x.external_id_normalized = sr.external_id_normalized
				JOIN models m ON m.id = x.model_id
				WHERE sr.source_id = ? AND sr.record_type = 'openrouter_model' AND sr.external_id NOT LIKE '~%'
				  AND m.listing_status = 'listed'
				ORDER BY sr.external_id""")
			.param(ctx.sourceId())
			.query((rs, n) -> new Row(rs.getString("external_id"), rs.getString("details"), rs.getObject("model_id", UUID.class)))
			.list();
		Map<String, Candidate> byPath = new TreeMap<>();
		for (Row r : rows) {
			if (r.details() == null || r.details().isBlank()) {
				ctx.warning(r.externalId(), "NO_DETAILS_LINK", null, "Model record has no links.details; endpoints not fetched");
				continue;
			}
			Candidate existing = byPath.get(r.details());
			if (existing == null) {
				byPath.put(r.details(), new Candidate(r.details(), r.modelId(), new ArrayList<>(List.of(r.externalId()))));
			}
			else {
				existing.openRouterIds().add(r.externalId());
				if (!existing.modelId().equals(r.modelId())) {
					ctx.warning(r.externalId(), "DETAILS_SHARED_BY_DIFFERENT_MODELS", null,
							"Shares " + r.details() + " with " + existing.openRouterIds().get(0) + " but maps to another model; first one used");
				}
			}
		}
		return byPath;
	}

	private boolean needsFetch(UUID sourceId, String detailsPath, Instant now) {
		Optional<OffsetDateTime> last = jdbc.sql("""
				SELECT retrieved_at FROM source_records
				WHERE source_id = ? AND record_type = ? AND external_id_normalized = ?""")
			.params(sourceId, RECORD_TYPE, SourceRecordWriter.normalize(detailsPath))
			.query(OffsetDateTime.class).optional();
		return last.isEmpty() || last.get().toInstant().isBefore(now.minus(props.endpointsStaleAfter()));
	}

	private WriteOutcome store(SyncContext ctx, Candidate c, JsonNode body, Instant now, Map<String, Optional<UUID>> providerCache,
			Set<String> doneThisRun) {
		JsonNode data = body.path("data");
		JsonNode list = data.path("endpoints");
		if (!list.isArray()) {
			throw new IllegalStateException("'data.endpoints' is not a list");
		}
		StoredRecord rec = records.upsert(new SourceRecordInput(ctx.sourceId(), RECORD_TYPE, c.detailsPath(),
				client.urlOf(OpenRouterClient.relativeToBase(c.detailsPath())), withoutVolatileFields(body), now, null,
				OpenRouterNormalizer.NORMALIZATION_VERSION, ctx.runId()));

		boolean changed = false;
		boolean created = false;
		Set<UUID> seen = new HashSet<>();
		Map<String, Boolean> tagsInThisList = new LinkedHashMap<>();
		for (JsonNode ep : list.values()) {
			String tag = OpenRouterNormalizer.text(ep, "tag");
			String providerName = OpenRouterNormalizer.text(ep, "provider_name");
			if (tag == null || providerName == null) {
				ctx.warning(c.detailsPath(), "ENDPOINT_WITHOUT_TAG", null, "An endpoint without tag or provider_name was ignored");
				continue;
			}
			String externalModelId = firstNonNull(OpenRouterNormalizer.text(ep, "model_id"), OpenRouterNormalizer.text(data, "id"),
					c.openRouterIds().get(0));
			if (tagsInThisList.put(externalModelId + "|" + tag, true) != null) {
				ctx.warning(c.detailsPath(), "DUPLICATE_ENDPOINT_TAG", null, "Endpoint tag '" + tag + "' listed twice; first kept");
				continue;
			}
			if (!doneThisRun.add(externalModelId + "|" + tag)) {
				// Already processed from another model's list in this run: processing it again could make its
				// prices flip between two versions. Keep it marked as seen for this model's list and move on.
				catalogue.findEndpointId(ctx.sourceId(), externalModelId, tag).ifPresent(seen::add);
				continue;
			}
			// The endpoint states its own model ("model_id"): link it to THAT model when we know it (order-independent);
			// otherwise to the model whose list this is.
			UUID endpointModel = catalogue.findExternalId(ctx.sourceId(), "openrouter_model_id", externalModelId)
				.map(link -> link.target().id())
				.orElse(c.modelId());
			Optional<UUID> owner = catalogue.findEndpointModel(ctx.sourceId(), externalModelId, tag);
			if (owner.isPresent() && !owner.get().equals(endpointModel)) {
				// Never silently move an endpoint to another model (same principle as P-12).
				ctx.warning(c.detailsPath(), "ENDPOINT_MODEL_CONFLICT", null, "Endpoint '" + externalModelId + "|" + tag
						+ "' already belongs to another model; existing link kept, this entry skipped");
				continue;
			}
			boolean firstTimeThisName = !providerCache.containsKey(providerName);
			UUID providerId = providerCache.computeIfAbsent(providerName, name -> catalogue
				.findExternalId(ctx.sourceId(), "openrouter_provider_name", name)
				.map(link -> link.target().id()))
				.orElse(null);
			if (providerId == null && firstTimeThisName) {   // warn once per provider name per run
				ctx.warning(c.detailsPath(), "PROVIDER_NOT_MATCHED", null,
						"Provider '" + providerName + "' is not in the provider list (run 'providers' first?); endpoint kept without a provider link");
			}
			JsonNode params = ep.path("supported_parameters");
			Upserted endpoint = catalogue.upsertEndpoint(new EndpointData(endpointModel, providerId, ctx.sourceId(),
					externalModelId, tag,
					null,   // offering (free/batch) is not stated per endpoint in the verified response shape
					providerName, OpenRouterNormalizer.text(ep, "name"), OpenRouterNormalizer.text(ep, "quantization"),
					OpenRouterNormalizer.positiveLong(ep, "context_length"), OpenRouterNormalizer.positiveLong(ep, "max_prompt_tokens"),
					OpenRouterNormalizer.positiveLong(ep, "max_completion_tokens"),
					params.isArray() ? CanonicalJson.toCanonicalString(params) : null,
					ep.path("status").isIntegralNumber() ? ep.path("status").asInt() : null), now);
			seen.add(endpoint.id());
			catalogue.ensureExternalId(ctx.sourceId(), "openrouter_endpoint_tag", externalModelId + "|" + tag,
					new Target(TargetKind.ENDPOINT, endpoint.id()), "source_native", now);

			PriceParser.Parsed parsed = PriceParser.parse(ep.path("pricing"));
			parsed.problems().forEach(p -> ctx.warning(c.detailsPath(), "PRICE_NOT_STORED", null, tag + ": " + p));
			boolean priceChanged = prices.syncPrices(endpoint.id(), parsed.rows(), rec.id(), now);

			created |= endpoint.created();
			changed |= endpoint.changed() || priceChanged;
		}
		int disappeared = catalogue.markUnseenEndpoints(c.modelId(), ctx.sourceId(), seen);
		if (rec.outcome() == WriteOutcome.INSERTED || created) {
			return WriteOutcome.INSERTED;
		}
		return changed || disappeared > 0 || rec.outcome() == WriteOutcome.UPDATED ? WriteOutcome.UPDATED : WriteOutcome.UNCHANGED;
	}

	/** Copy of the response without live measurements (they are not stored and would make every run look "changed"). */
	static JsonNode withoutVolatileFields(JsonNode body) {
		JsonNode copy = body.deepCopy();
		JsonNode list = copy.path("data").path("endpoints");
		if (list.isArray()) {
			for (JsonNode ep : list.values()) {
				if (ep instanceof ObjectNode o) {
					for (String key : List.copyOf(o.propertyNames())) {
						if (VOLATILE_PREFIXES.stream().anyMatch(key::startsWith)) {
							o.remove(key);
						}
					}
				}
			}
		}
		return copy;
	}

	private void pause() {
		try {
			Thread.sleep(props.endpointsRequestInterval().toMillis());
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new SyncCancelledException();
		}
	}

	@SafeVarargs
	private static <T> T firstNonNull(T... values) {
		for (T v : values) {
			if (v != null) {
				return v;
			}
		}
		return null;
	}
}
