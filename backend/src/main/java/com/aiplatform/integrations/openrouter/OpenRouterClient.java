package com.aiplatform.integrations.openrouter;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.aiplatform.common.http.ExternalCallException;
import com.aiplatform.common.http.HttpClientConfig.ExternalRestClientFactory;
import com.aiplatform.common.http.RetryingHttpExecutor;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

/**
 * HTTP calls to OpenRouter's public catalogue API. Phase 1: anonymous GET requests only, no API key
 * (approved, $0). Responses are returned as JSON trees so the raw payload can be stored unchanged
 * (after sanitizing) for provenance.
 * <p>
 * Verified 2026-12-01 (docs + anonymous requests): {@code GET /models?output_modalities=all} returns
 * {@code {data:[...], total_count, links:{next}}}; {@code GET /providers} returns {@code {data:[...]}}.
 */
@Component
public class OpenRouterClient {

	static final String MODELS_PATH = "/models?output_modalities=all";
	static final String PROVIDERS_PATH = "/providers";

	private final RestClient http;
	private final RetryingHttpExecutor retry;
	private final OpenRouterProperties props;

	public OpenRouterClient(ExternalRestClientFactory factory, RetryingHttpExecutor retry, OpenRouterProperties props) {
		this.http = factory.create(props.baseUrl());
		this.retry = retry;
		this.props = props;
	}

	/** Public URL of a path, for provenance records (no credentials are ever part of it). */
	public String urlOf(String path) {
		return props.baseUrl() + path;
	}

	/** All models of all modalities, following {@code links.next} if OpenRouter ever paginates. */
	public List<JsonNode> listModels() {
		List<JsonNode> all = new ArrayList<>();
		Set<String> visited = new HashSet<>();
		String next = MODELS_PATH;
		for (int page = 0; next != null; page++) {
			if (page >= props.maxPages()) {
				throw new ExternalCallException("TOO_MANY_PAGES", null,
						"openrouter GET /models: stopped after " + props.maxPages() + " pages", null);
			}
			if (!visited.add(next)) {
				break;   // the same page twice would loop forever
			}
			JsonNode body = get(next, "openrouter GET /models (page " + (page + 1) + ")");
			JsonNode data = body.path("data");
			if (!data.isArray()) {
				throw new ExternalCallException("MALFORMED_RESPONSE", null, "openrouter GET /models: 'data' is not a list", null);
			}
			data.values().forEach(all::add);
			JsonNode nextNode = body.path("links").path("next");
			next = nextNode.isString() && !nextNode.asString().isBlank() ? nextNode.asString() : null;
		}
		return all;
	}

	public List<JsonNode> listProviders() {
		JsonNode body = get(PROVIDERS_PATH, "openrouter GET /providers");
		JsonNode data = body.path("data");
		if (!data.isArray()) {
			throw new ExternalCallException("MALFORMED_RESPONSE", null, "openrouter GET /providers: 'data' is not a list", null);
		}
		return List.copyOf(data.values());
	}

	/**
	 * Endpoints of one model. {@code detailsPath} is OpenRouter's own {@code links.details} value, e.g.
	 * {@code /api/v1/models/liquid/lfm-3-1.7b-20261106/endpoints}; it is used as given (not reconstructed).
	 */
	public JsonNode getEndpoints(String detailsPath) {
		return get(relativeToBase(detailsPath), "openrouter GET " + detailsPath);
	}

	/** Our base URL already ends with /api/v1, and links.details starts with it: strip that prefix once. */
	static String relativeToBase(String detailsPath) {
		if (detailsPath == null || !detailsPath.startsWith("/api/v1/") || detailsPath.contains("..")) {
			throw new ExternalCallException("UNEXPECTED_DETAILS_PATH", null, "unexpected links.details path", null);
		}
		return detailsPath.substring("/api/v1".length());
	}

	private JsonNode get(String pathOrUrl, String operation) {
		JsonNode body = retry.execute(operation, () -> pathOrUrl.startsWith("http")
				? http.get().uri(URI.create(pathOrUrl)).retrieve().body(JsonNode.class)
				: http.get().uri(pathOrUrl).retrieve().body(JsonNode.class));
		if (body == null || !body.isObject()) {
			throw new ExternalCallException("MALFORMED_RESPONSE", null, operation + ": response is not a JSON object", null);
		}
		return body;
	}
}
