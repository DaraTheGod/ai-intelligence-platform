package com.aiplatform.integrations.openrouter;

import java.time.Duration;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * OpenRouter settings. Phase 1 uses only anonymous, free catalogue GET requests (DECISIONS #16, #33).
 *
 * @param baseUrl                   API base, e.g. https://openrouter.ai/api/v1 (tests point this at a fake server)
 * @param maxPages                  safety limit when following "links.next" pagination
 * @param endpointsRequestInterval  pause between per-model endpoint requests (polite throttle; 1s ≈ 12 min for all)
 * @param endpointsStaleAfter       endpoints fetched more recently than this are not fetched again (unless forced)
 */
@Validated
@ConfigurationProperties(prefix = "app.sources.openrouter")
public record OpenRouterProperties(@NotBlank String baseUrl, @Min(1) @Max(1000) int maxPages,
		@NotNull Duration endpointsRequestInterval, @NotNull Duration endpointsStaleAfter) {
}
