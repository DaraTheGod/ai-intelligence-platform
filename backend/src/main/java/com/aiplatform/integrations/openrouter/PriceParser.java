package com.aiplatform.integrations.openrouter;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.aiplatform.catalogue.PriceRepository.PriceRow;
import com.aiplatform.common.json.CanonicalJson;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Turns an OpenRouter {@code pricing} object into exact price rows (decision P-10).
 * <ul>
 *   <li>Values arrive as strings like {@code "0.00000006"}; they become exact {@link BigDecimal}s and the
 *       original text is kept.</li>
 *   <li>{@code "-1"} is OpenRouter's "price varies" marker → {@code is_variable = true}, no amount.</li>
 *   <li>{@code overrides} = tiers. Two kinds were seen in real data (2026-12-01):
 *       by input size ({@code min_prompt_tokens}) and by time of day ({@code utc_start}, {@code utc_end},
 *       {@code utc_days}). Time conditions are stored exactly as received and NOT interpreted (P-14).</li>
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
		for (Map.Entry<String, JsonNode> e : pricing.properties()) {
			if (!e.getKey().equals("overrides")) {
				addPrice(e.getKey(), e.getValue(), null, null, rows, problems);
			}
		}
		JsonNode overrides = pricing.path("overrides");
		if (overrides.isArray()) {
			for (JsonNode tier : overrides.values()) {
				if (tier.isObject()) {
					addTier(tier, rows, problems);
				}
				else {
					problems.add("overrides: a tier that is not an object was ignored");
				}
			}
		}
		return new Parsed(rows, problems);
	}

	/**
	 * One tier. Keys are split by what they are, using only what the data shows:
	 * known price components → prices; {@code min_prompt_tokens} → input-size tier; {@code utc_*} → time
	 * conditions; any other key holding a TEXT value → price ("other"), since all prices are strings;
	 * any other non-text key → kept as an (uninterpreted) condition, with a note.
	 */
	private static void addTier(JsonNode tier, List<PriceRow> rows, List<String> problems) {
		Long minPromptTokens = null;
		JsonNode min = tier.path("min_prompt_tokens");
		if (!min.isMissingNode() && !min.isNull()) {
			if (!min.isIntegralNumber() || min.asLong() <= 0) {
				problems.add("overrides: tier with an invalid min_prompt_tokens was ignored");
				return;
			}
			minPromptTokens = min.asLong();
		}
		ObjectNode conditions = JsonNodeFactory.instance.objectNode();
		List<Map.Entry<String, JsonNode>> priceEntries = new ArrayList<>();
		for (Map.Entry<String, JsonNode> e : tier.properties()) {
			String key = e.getKey();
			JsonNode v = e.getValue();
			if (key.equals("min_prompt_tokens")) {
				continue;
			}
			if (KNOWN_COMPONENTS.contains(key)) {
				priceEntries.add(e);
			}
			else if (key.startsWith("utc_")) {
				conditions.set(key, v.deepCopy());
			}
			else if (v.isString()) {
				priceEntries.add(e);
			}
			else {
				conditions.set(key, v.deepCopy());
				problems.add("overrides: unrecognised tier key '" + key + "' kept as an uninterpreted condition");
			}
		}
		if (minPromptTokens == null && conditions.isEmpty()) {
			problems.add("overrides: tier without any condition was ignored");
			return;
		}
		String conditionsJson = conditions.isEmpty() ? null : CanonicalJson.toCanonicalString(conditions);
		for (Map.Entry<String, JsonNode> e : priceEntries) {
			addPrice(e.getKey(), e.getValue(), minPromptTokens, conditionsJson, rows, problems);
		}
	}

	private static void addPrice(String key, JsonNode v, Long tier, String conditionsJson, List<PriceRow> rows,
			List<String> problems) {
		if (v.isNull() || v.isMissingNode()) {
			return;   // not stated
		}
		if (!v.isString() && !v.isNumber()) {
			problems.add(key + ": value is not a number or text");
			return;
		}
		String raw = v.isString() ? v.asString().strip() : v.asString();
		if (raw.isEmpty()) {
			return;   // not stated
		}
		String component = KNOWN_COMPONENTS.contains(key) ? key : "other";
		String unit = DOCUMENTED_UNITS.getOrDefault(key, "unknown");
		if (raw.equals("-1")) {
			rows.add(new PriceRow(component, key, unit, null, raw, true, tier, conditionsJson));
			return;
		}
		BigDecimal amount;
		try {
			amount = new BigDecimal(raw);
		}
		catch (NumberFormatException ex) {
			problems.add(key + ": value '" + abbreviate(raw) + "' is not a number");
			return;
		}
		if (amount.signum() < 0) {
			problems.add(key + ": negative value '" + abbreviate(raw) + "' is not a documented marker");
			return;
		}
		rows.add(new PriceRow(component, key, unit, amount, raw, false, tier, conditionsJson));
	}

	private static String abbreviate(String s) {
		return s.length() <= 40 ? s : s.substring(0, 39) + "…";
	}
}
