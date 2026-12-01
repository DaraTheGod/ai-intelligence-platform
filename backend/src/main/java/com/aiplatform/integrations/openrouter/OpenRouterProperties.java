package com.aiplatform.integrations.openrouter;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * OpenRouter settings. Phase 1 uses only anonymous, free catalogue GET requests (DECISIONS #16, #33).
 *
 * @param baseUrl  API base, e.g. https://openrouter.ai/api/v1 (tests point this at a fake server)
 * @param maxPages safety limit when following "links.next" pagination
 */
@Validated
@ConfigurationProperties(prefix = "app.sources.openrouter")
public record OpenRouterProperties(@NotBlank String baseUrl, @Min(1) @Max(1000) int maxPages) {
}
