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
 * @param organizations    approved creator allow-list (P-11, DECISIONS #29)
 * @param pipelineTags     approved pipeline tags (P-11)
 * @param importApproved   a REAL import runs only when true. It stays false by default and is switched on only for
 *                         the run the owner approved after reviewing the dry-run counts (DECISIONS #29).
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
		List<Long> reportDownloadThresholds) {

	public HuggingFaceProperties {
		reportDownloadThresholds = reportDownloadThresholds == null ? List.of() : List.copyOf(reportDownloadThresholds);
	}

	public boolean hasToken() {
		return token != null && !token.isBlank();
	}

	@Override
	public String toString() {
		return "HuggingFaceProperties[baseUrl=" + baseUrl + ", token=" + (hasToken() ? "<set>" : "<none>")
				+ ", organizations=" + organizations.size() + ", pipelineTags=" + pipelineTags + "]";
	}
}
