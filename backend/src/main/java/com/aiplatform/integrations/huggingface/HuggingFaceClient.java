package com.aiplatform.integrations.huggingface;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.OptionalInt;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.aiplatform.common.http.ExternalCallException;
import com.aiplatform.common.http.HttpClientConfig.ExternalRestClientFactory;
import com.aiplatform.common.http.RateLimitHeaders;
import com.aiplatform.common.http.RetryingHttpExecutor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

/**
 * Hugging Face Hub API calls (verified 2026-12-01 by anonymous GET):
 * <ul>
 *   <li>{@code GET /models?author=..&pipeline_tag=..&limit=..&expand[]=..} returns a JSON list of repos;
 *       the next page is in the {@code Link: <url>; rel="next"} header (cursor).</li>
 *   <li>{@code GET /models/{repo}} returns one repo.</li>
 *   <li>Rate limit headers: {@code RateLimit: "api";r=<remaining>;t=<seconds>} (500 per 5 min anonymous).</li>
 * </ul>
 * Only selected metadata fields are requested ({@code expand[]}); README text and file lists are not fetched.
 */
@Component
public class HuggingFaceClient {

	/**
	 * Fields requested per repo. Each was verified to work on 2026-12-01. "downloads" = downloads in the last
	 * 30 days (huggingface_hub ModelInfo); it is used only for the import selection (DECISIONS #48)
	 * and is removed before anything is stored (it changes daily and is not a quality signal).
	 */
	static final List<String> EXPAND = List.of("cardData", "safetensors", "tags", "pipeline_tag", "gated",
			"createdAt", "lastModified", "sha", "downloads");

	private static final Logger log = LoggerFactory.getLogger(HuggingFaceClient.class);
	private static final Pattern NEXT_LINK = Pattern.compile("<([^>]+)>\\s*;\\s*rel=\"?next\"?");

	/** Abstraction over Thread.sleep so tests can record pauses. */
	@FunctionalInterface
	public interface Pauser {
		void pause(Duration d) throws InterruptedException;
	}

	private final RestClient http;
	private final RetryingHttpExecutor retry;
	private final HuggingFaceProperties props;
	private final URI base;
	private Pauser pauser = d -> Thread.sleep(d.toMillis());

	public HuggingFaceClient(ExternalRestClientFactory factory, RetryingHttpExecutor retry, HuggingFaceProperties props) {
		this.http = factory.create(props.baseUrl());
		this.retry = retry;
		this.props = props;
		this.base = URI.create(props.baseUrl());
	}

	void setPauser(Pauser pauser) {
		this.pauser = pauser;
	}

	/** Public, credential-free URL of a repo's API record (for provenance). */
	public String repoApiUrl(String repoId) {
		return props.baseUrl() + "/models/" + repoId;
	}

	/** All repos of one author with one pipeline tag, following cursor pages. */
	public List<JsonNode> listModels(String author, String pipelineTag) {
		StringBuilder first = new StringBuilder(props.baseUrl()).append("/models?author=").append(enc(author))
			.append("&pipeline_tag=").append(enc(pipelineTag)).append("&limit=").append(props.pageSize());
		for (String e : EXPAND) {
			first.append("&expand%5B%5D=").append(enc(e));
		}
		List<JsonNode> all = new ArrayList<>();
		Set<String> visited = new HashSet<>();
		URI next = URI.create(first.toString());
		for (int page = 1; next != null; page++) {
			if (page > props.maxPages()) {
				throw new ExternalCallException("TOO_MANY_PAGES", null,
						"huggingface list " + author + "/" + pipelineTag + ": stopped after " + props.maxPages() + " pages", null);
			}
			if (!visited.add(next.toString())) {
				break;
			}
			URI uri = next;
			ResponseEntity<JsonNode> response = retry.execute("huggingface GET /models?author=" + author + " (page " + page + ")",
					() -> request(uri).toEntity(JsonNode.class));
			JsonNode body = response.getBody();
			if (body == null || !body.isArray()) {
				throw new ExternalCallException("MALFORMED_RESPONSE", null, "huggingface list: response is not a JSON list", null);
			}
			body.values().forEach(all::add);
			respectRateLimit(response.getHeaders());
			next = nextPage(response.getHeaders().getFirst(HttpHeaders.LINK));
		}
		return all;
	}

	/**
	 * One repo by id, with the same selected fields as the list (verified 2026-12-01: {@code expand[]} works here too).
	 * A renamed repo is redirected (HTTP 307) and the answer carries the NEW id.
	 */
	public JsonNode getModel(String repoId) {
		if (!repoId.matches("^[A-Za-z0-9][A-Za-z0-9._-]*/[A-Za-z0-9][A-Za-z0-9._-]*$")) {
			throw new ExternalCallException("INVALID_REPO_ID", null, "not a Hugging Face repo id", null);
		}
		StringBuilder url = new StringBuilder(props.baseUrl()).append("/models/").append(repoId).append('?');
		for (int i = 0; i < EXPAND.size(); i++) {
			url.append(i == 0 ? "" : "&").append("expand%5B%5D=").append(enc(EXPAND.get(i)));
		}
		URI uri = URI.create(url.toString());
		ResponseEntity<JsonNode> response = retry.execute("huggingface GET /models/" + repoId,
				() -> request(uri).toEntity(JsonNode.class));
		respectRateLimit(response.getHeaders());
		if (response.getBody() == null || !response.getBody().isObject()) {
			throw new ExternalCallException("MALFORMED_RESPONSE", null, "huggingface repo: response is not a JSON object", null);
		}
		return response.getBody();
	}

	private RestClient.ResponseSpec request(URI uri) {
		RestClient.RequestHeadersSpec<?> spec = http.get().uri(uri);
		if (props.hasToken()) {
			spec = spec.header(HttpHeaders.AUTHORIZATION, "Bearer " + props.token());
		}
		return spec.retrieve();
	}

	/**
	 * Follows the cursor link only if it stays on the configured Hugging Face host and the models list path:
	 * a response header can never send our client somewhere else.
	 */
	URI nextPage(String linkHeader) {
		if (linkHeader == null) {
			return null;
		}
		Matcher m = NEXT_LINK.matcher(linkHeader);
		if (!m.find()) {
			return null;
		}
		URI next = URI.create(m.group(1));
		boolean sameOrigin = base.getScheme().equalsIgnoreCase(next.getScheme())
				&& base.getHost().equalsIgnoreCase(next.getHost()) && base.getPort() == next.getPort();
		if (!sameOrigin || next.getPath() == null || !next.getPath().equals(base.getPath() + "/models")) {
			throw new ExternalCallException("UNEXPECTED_NEXT_LINK", null, "huggingface: pagination link points elsewhere", null);
		}
		return next;
	}

	/** If few requests remain in the current window, wait for it to reset (bounded by maxPause). */
	void respectRateLimit(HttpHeaders headers) {
		OptionalInt remaining = RateLimitHeaders.huggingFaceRemaining(headers);
		if (remaining.isEmpty() || remaining.getAsInt() >= props.minRemaining()) {
			return;
		}
		Duration wait = RateLimitHeaders.huggingFaceReset(headers.getFirst("RateLimit")).orElse(Duration.ofSeconds(60));
		if (wait.compareTo(props.maxPause()) > 0) {
			throw new ExternalCallException("HTTP_RATE_LIMITED", null,
					"huggingface: rate-limit window resets in " + wait.toSeconds() + "s (over the pause limit)", null);
		}
		log.info("Hugging Face rate limit: {} request(s) left; pausing {}s", remaining.getAsInt(), wait.toSeconds());
		try {
			pauser.pause(wait);
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new ExternalCallException("INTERRUPTED", null, "huggingface: interrupted while pausing", e);
		}
	}

	private static String enc(String s) {
		return URLEncoder.encode(s, StandardCharsets.UTF_8);
	}
}
