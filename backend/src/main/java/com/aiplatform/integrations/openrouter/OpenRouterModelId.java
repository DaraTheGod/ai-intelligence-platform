package com.aiplatform.integrations.openrouter;

import java.util.Locale;

/**
 * Parses OpenRouter model IDs (formats verified against the real catalogue on 2026-12-01):
 * <ul>
 *   <li>{@code qwen/qwen3-14b}: a model ("author/slug")</li>
 *   <li>{@code qwen/qwen3-14b:free}, {@code ...:batch}: an OFFERING of the same model (price/limits differ);
 *       it is not a different model</li>
 *   <li>{@code ~google/gemini-hydrogen-latest}: an ALIAS that points to another model ({@code alias_target.slug})</li>
 * </ul>
 *
 * @param raw      exactly as received
 * @param alias    true for "~..." ids
 * @param base     "author/slug" without "~" and without ":offering", lowercased; this becomes our model slug
 * @param author   the part before "/" (OpenRouter's author namespace), lowercased
 * @param offering "free", "batch", ... or null
 */
public record OpenRouterModelId(String raw, boolean alias, String base, String author, String offering) {

	public static OpenRouterModelId parse(String raw) {
		if (raw == null || raw.isBlank()) {
			throw new IllegalArgumentException("empty OpenRouter model id");
		}
		String s = raw.strip();
		boolean alias = s.startsWith("~");
		if (alias) {
			s = s.substring(1);
		}
		String offering = null;
		int colon = s.indexOf(':');
		if (colon >= 0) {
			offering = s.substring(colon + 1).toLowerCase(Locale.ROOT);
			s = s.substring(0, colon);
			if (offering.isBlank()) {
				offering = null;
			}
		}
		int slash = s.indexOf('/');
		if (slash <= 0 || slash == s.length() - 1 || s.indexOf('/', slash + 1) >= 0) {
			throw new IllegalArgumentException("OpenRouter model id is not 'author/slug': " + raw);
		}
		String base = s.toLowerCase(Locale.ROOT);
		return new OpenRouterModelId(raw.strip(), alias, base, base.substring(0, slash), offering);
	}

	public boolean isOffering() {
		return offering != null;
	}
}
