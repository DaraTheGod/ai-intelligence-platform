package com.aiplatform.integrations.openrouter;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.aiplatform.catalogue.PriceRepository.PriceRow;
import tools.jackson.databind.JsonNode;

/**
 * Turns an OpenRouter {@code pricing} object into exact price rows (decision P-10).
 * <ul>
 *   <li>Values arrive as strings like {@code "0.00000006"}; they become exact {@link BigDecimal}s and the
 *       original text is kept.</li>
 *   <li>{@code "-1"} is OpenRouter's "price varies" marker → {@code is_variable = true}, no amount.</li>
 *   <li>{@code overrides} = tiered prices, e.g. {@code [{"min_prompt_tokens":272000,"prompt":"0.000016",...}]}.</li>
 *   <li><b>Units are only stated where documented</b> (2026-12-01): prompt and completion are USD per token,
 *       request is per request. All other components keep unit "unknown" rather than a guess.</li>
 *   <li>Unreadable values are reported as problems, never stored as 0.</li>
 * </ul>
 */
public final class PriceParser {

	/** Components our vocabulary knows (V6 CHECK); others are stored as "other" with their raw key. */
	static final Set<String> KNOWN_COMPONENTS = Set.of("prompt", "completion", "request", "image", "image_output",
			"image_token", "audio", "audio_output", "input_audio_cache", "input_cache_read", "input_cache_write",
			"input_cache_write_1h", "internal_reasoning", "web_search", "discount");

	/** Units confirmed by OpenRouter's documentation. Everything else is "unknown". */
	static final Map<String, String> DOCUMENTED_UNITS = Map.of(
			"prompt", "per_token", "completion", "per_token", "request", "per_request");

	private PriceParser() {
	}

	/** Parsed rows plus human-readable problems (e.g. "image: value 'abc' is not a number"). */
	public record Parsed(List<PriceRow> rows, List<String> problems) {
	}

	public static Parsed parse(JsonNode pricing) {
		List<PriceRow> rows = new ArrayList<>();
		List<String> problems = new ArrayList<>();
		if (pricing == null || !pricing.isObject()) {
			return new Parsed(rows, problems);
		}
		addComponents(pricing, null, rows, problems);
		JsonNode overrides = pricing.path("overrides");
		if (overrides.isArray()) {
			for (JsonNode tier : overrides.values()) {
				JsonNode min = tier.path("min_prompt_tokens");
				if (!min.isIntegralNumber() || min.asLong() <= 0) {
					problems.add("overrides: tier without a valid min_prompt_tokens was ignored");
					continue;
				}
				addComponents(tier, min.asLong(), rows, problems);
			}
		}
		return new Parsed(rows, problems);
	}

	private static void addComponents(JsonNode obj, Long tier, List<PriceRow> rows, List<String> problems) {
		for (Map.Entry<String, JsonNode> e : obj.properties()) {
			String key = e.getKey();
			if (key.equals("overrides") || key.equals("min_prompt_tokens")) {
				continue;
			}
			JsonNode v = e.getValue();
			if (v.isNull() || v.isMissingNode()) {
				continue;   // not stated
			}
			if (!v.isString() && !v.isNumber()) {
				problems.add(key + ": value is not a number or text");
				continue;
			}
			String raw = v.isString() ? v.asString().strip() : v.asString();
			if (raw.isEmpty()) {
				continue;   // not stated
			}
			String component = KNOWN_COMPONENTS.contains(key) ? key : "other";
			String unit = DOCUMENTED_UNITS.getOrDefault(key, "unknown");
			if (raw.equals("-1")) {
				rows.add(new PriceRow(component, key, unit, null, raw, true, tier));
				continue;
			}
			BigDecimal amount;
			try {
				amount = new BigDecimal(raw);
			}
			catch (NumberFormatException ex) {
				problems.add(key + ": value '" + abbreviate(raw) + "' is not a number");
				continue;
			}
			if (amount.signum() < 0) {
				problems.add(key + ": negative value '" + abbreviate(raw) + "' is not a documented marker");
				continue;
			}
			rows.add(new PriceRow(component, key, unit, amount, raw, false, tier));
		}
	}

	private static String abbreviate(String s) {
		return s.length() <= 40 ? s : s.substring(0, 39) + "…";
	}
}
