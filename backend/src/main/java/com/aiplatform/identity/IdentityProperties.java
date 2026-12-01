package com.aiplatform.identity;

import java.util.Locale;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Rule 5 of P-12: creator organizations are the same automatically only when their names are equal ignoring
 * case (e.g. OpenRouter "qwen" and Hugging Face "Qwen"). Any OTHER mapping (e.g. OpenRouter "liquid" ↔
 * Hugging Face "LiquidAI") must be approved by the owner and listed here: Hugging Face author → our
 * organization slug. Empty by default.
 */
@ConfigurationProperties(prefix = "app.identity")
public record IdentityProperties(Map<String, String> organizationAliases) {

	public IdentityProperties {
		organizationAliases = organizationAliases == null ? Map.of() : Map.copyOf(organizationAliases);
	}

	/** Our organization slug for a Hugging Face author. */
	public String organizationSlugForHfAuthor(String author) {
		String key = author.toLowerCase(Locale.ROOT);
		for (Map.Entry<String, String> e : organizationAliases.entrySet()) {
			if (e.getKey().toLowerCase(Locale.ROOT).equals(key)) {
				return e.getValue().toLowerCase(Locale.ROOT);
			}
		}
		return key;
	}
}
