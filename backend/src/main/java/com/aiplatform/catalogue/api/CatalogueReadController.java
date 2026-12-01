package com.aiplatform.catalogue.api;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import com.aiplatform.catalogue.api.CatalogueQueries.Endpoint;
import com.aiplatform.catalogue.api.CatalogueQueries.LineageLink;
import com.aiplatform.catalogue.api.CatalogueQueries.ModelDetail;
import com.aiplatform.catalogue.api.CatalogueQueries.ModelFilter;
import com.aiplatform.catalogue.api.CatalogueQueries.ModelSummary;
import com.aiplatform.catalogue.api.CatalogueQueries.Organization;
import com.aiplatform.catalogue.api.CatalogueQueries.Price;
import com.aiplatform.catalogue.api.CatalogueQueries.Provenance;
import com.aiplatform.catalogue.api.CatalogueQueries.Provider;
import com.aiplatform.catalogue.api.CatalogueQueries.Source;
import com.aiplatform.catalogue.api.CatalogueQueries.Variant;
import com.aiplatform.common.api.ApiErrors.NotFoundException;
import com.aiplatform.common.api.PageResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-only catalogue API (slice 9, PHASE_1_PLAN §8). Public within the private, localhost-only setup.
 * A model that was merged into another answers with 308 + Location of the surviving model.
 */
@RestController
@RequestMapping("/api/v1")
public class CatalogueReadController {

	private final CatalogueQueries queries;

	public CatalogueReadController(CatalogueQueries queries) {
		this.queries = queries;
	}

	@GetMapping("/models")
	public PageResponse<ModelSummary> models(@RequestParam(required = false) String q,
			@RequestParam(required = false) String creator, @RequestParam(required = false) String provider,
			@RequestParam(required = false) String inputModality, @RequestParam(required = false) String outputModality,
			@RequestParam(required = false) Long minContext, @RequestParam(required = false) String openness,
			@RequestParam(required = false) Boolean hasEndpoints, @RequestParam(required = false) String kind,
			@RequestParam(defaultValue = "false") boolean includeNotSeen, @RequestParam(required = false) String source,
			@RequestParam(required = false) String sort, @RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "20") int size) {
		return queries.listModels(new ModelFilter(q, creator, provider, inputModality, outputModality, minContext, openness,
				hasEndpoints, kind, includeNotSeen, source, sort), page, size);
	}

	@GetMapping("/models/{id}")
	public ResponseEntity<?> model(@PathVariable UUID id) {
		return redirectIfMerged(id, "").orElseGet(() -> (ResponseEntity<?>) ResponseEntity.ok(queries.modelDetail(requireModel(id))));
	}

	@GetMapping("/models/{id}/variants")
	public ResponseEntity<?> variants(@PathVariable UUID id) {
		return redirectIfMerged(id, "/variants").orElseGet(() -> (ResponseEntity<?>) ResponseEntity.ok(queries.variants(requireModel(id).id())));
	}

	@GetMapping("/models/{id}/lineage")
	public ResponseEntity<?> lineage(@PathVariable UUID id) {
		return redirectIfMerged(id, "/lineage").orElseGet(() -> (ResponseEntity<?>) ResponseEntity.ok(queries.lineage(requireModel(id).id())));
	}

	@GetMapping("/models/{id}/endpoints")
	public ResponseEntity<?> modelEndpoints(@PathVariable UUID id,
			@RequestParam(defaultValue = "false") boolean includeNotSeen) {
		return redirectIfMerged(id, "/endpoints")
			.orElseGet(() -> (ResponseEntity<?>) ResponseEntity.ok(queries.endpointsOfModel(requireModel(id).id(), includeNotSeen)));
	}

	@GetMapping("/models/{id}/provenance")
	public ResponseEntity<?> provenance(@PathVariable UUID id) {
		return redirectIfMerged(id, "/provenance").orElseGet(() -> (ResponseEntity<?>) ResponseEntity.ok(queries.provenance(requireModel(id).id())));
	}

	@GetMapping("/organizations")
	public PageResponse<Organization> organizations(@RequestParam(required = false) String q,
			@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
		return queries.organizations(q, page, size);
	}

	@GetMapping("/organizations/{id}")
	public Organization organization(@PathVariable UUID id) {
		return queries.organization(id).orElseThrow(() -> new NotFoundException("Organization"));
	}

	@GetMapping("/providers")
	public PageResponse<Provider> providers(@RequestParam(required = false) String q,
			@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
		return queries.providers(q, page, size);
	}

	@GetMapping("/providers/{id}")
	public Provider provider(@PathVariable UUID id) {
		return queries.provider(id).orElseThrow(() -> new NotFoundException("Provider"));
	}

	@GetMapping("/providers/{id}/endpoints")
	public PageResponse<Endpoint> providerEndpoints(@PathVariable UUID id, @RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "20") int size) {
		queries.provider(id).orElseThrow(() -> new NotFoundException("Provider"));
		return queries.endpointsOfProvider(id, page, size);
	}

	@GetMapping("/endpoints/{id}")
	public Endpoint endpoint(@PathVariable UUID id) {
		return queries.endpoint(id).orElseThrow(() -> new NotFoundException("Endpoint"));
	}

	@GetMapping("/endpoints/{id}/price-history")
	public List<Price> priceHistory(@PathVariable UUID id) {
		queries.endpoint(id).orElseThrow(() -> new NotFoundException("Endpoint"));
		return queries.priceHistory(id);
	}

	@GetMapping("/sources")
	public List<Source> sources() {
		return queries.sources();
	}

	private ModelSummary requireModel(UUID id) {
		return queries.model(id).orElseThrow(() -> new NotFoundException("Model"));
	}

	/** 308 to the surviving model when this model was merged (owner-confirmed, P-12). */
	private java.util.Optional<ResponseEntity<?>> redirectIfMerged(UUID id, String suffix) {
		return queries.mergedInto(id).map(survivor -> ResponseEntity.status(HttpStatus.PERMANENT_REDIRECT)
			.location(URI.create("/api/v1/models/" + survivor + suffix)).build());
	}
}
