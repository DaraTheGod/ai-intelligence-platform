package com.aiplatform.integrations.huggingface;

import java.time.Duration;
import java.util.List;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Hugging Face Hub settings (P-6, P-11). Anonymous by default; an optional read token ({@code HF_TOKEN} in .env)
 * only raises rate limits. The token is sent as a header and never logged or stored.
 *
 * @param baseUrl          e.g. https://huggingface.co/api (tests point this at a fake server)
 * @param token            optional read token; blank = anonymous
 * @param pageSize         repos per list request (max 1000)
 * @param maxPages         safety limit per organization + pipeline tag
 * @param minRemaining     when the RateLimit header says fewer requests remain, pause until the window resets
 * @param maxPause         longest pause allowed for a rate-limit window reset
 * @param organizations    SEED creator list (P-11, DECISIONS #29). Not the only path: see discoverLinkedCreators
 * @param pipelineTags     approved pipeline tags (P-11)
 * @param importApproved   a REAL import runs only when true. It stays false by default and is switched on only for
 *                         the run the owner approved after reviewing the dry-run counts (DECISIONS #29).
 * @param minDownloads     D-2 selection (DECISIONS #48): a listed repo is selected with at least this many downloads in
 *                         the last 30 days. 0 = no threshold. Downloads are used for selection only, never stored.
 * @param alwaysIncludeOrganizations D-2 exception 2: every eligible repo of these creators is selected
 * @param discoverLinkedCreators     DECISIONS #56: every Hugging Face creator that OpenRouter links to is listed too,
 *                         so new creators are found automatically on every run
 */
@Validated
@ConfigurationProperties(prefix = "app.sources.huggingface")
public record HuggingFaceProperties(
		@NotBlank String baseUrl,
		String token,
		@Min(1) @Max(1000) int pageSize,
		@Min(1) @Max(100) int maxPages,
		@Min(0) @Max(500) int minRemaining,
		@NotNull Duration maxPause,
		@NotEmpty List<String> organizations,
		@NotEmpty List<String> pipelineTags,
		boolean importApproved,
		@Min(0) long minDownloads,
		List<String> alwaysIncludeOrganizations,
		boolean discoverLinkedCreators) {

	public HuggingFaceProperties {
		alwaysIncludeOrganizations = alwaysIncludeOrganizations == null ? List.of() : List.copyOf(alwaysIncludeOrganizations);
	}

	public boolean hasToken() {
		return token != null && !token.isBlank();
	}

	@Override
	public String toString() {
		return "HuggingFaceProperties[baseUrl=" + baseUrl + ", token=" + (hasToken() ? "<set>" : "<none>")
				+ ", organizations=" + organizations.size() + ", pipelineTags=" + pipelineTags + ", minDownloads=" + minDownloads
				+ ", discoverLinkedCreators=" + discoverLinkedCreators + "]";
	}
}
