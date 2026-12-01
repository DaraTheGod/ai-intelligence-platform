package com.aiplatform.sources;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Removes third-party benchmark data from source payloads BEFORE anything is hashed or stored
 * (decision P-3, DECISIONS.md #13).
 * <p>
 * OpenRouter's model objects contain a {@code benchmarks} object with Artificial Analysis scores.
 * Any object property named {@code benchmarks} or {@code artificial_analysis}, at any depth, is removed.
 * The database has its own CHECK constraints as a second line of defence (V4 migration).
 */
public final class PayloadSanitizer {

	static final Set<String> FORBIDDEN_KEYS = Set.of("benchmarks", "artificial_analysis");

	private PayloadSanitizer() {
	}

	/** Result: a sanitized deep copy (the input is never modified) and the JSON paths that were removed. */
	public record Sanitized(JsonNode payload, List<String> removedPaths) {
	}

	public static Sanitized sanitize(JsonNode payload) {
		if (payload == null) {
			throw new IllegalArgumentException("payload must not be null");
		}
		JsonNode copy = payload.deepCopy();
		List<String> removed = new ArrayList<>();
		strip(copy, "$", removed);
		return new Sanitized(copy, List.copyOf(removed));
	}

	private static void strip(JsonNode node, String path, List<String> removed) {
		if (node.isObject()) {
			ObjectNode object = (ObjectNode) node;
			for (String key : List.copyOf(object.propertyNames())) {
				if (FORBIDDEN_KEYS.contains(key)) {
					object.remove(key);
					removed.add(path + "." + key);
				}
			}
			for (Map.Entry<String, JsonNode> e : object.properties()) {
				strip(e.getValue(), path + "." + e.getKey(), removed);
			}
		}
		else if (node.isArray()) {
			int i = 0;
			for (JsonNode child : node.values()) {
				strip(child, path + "[" + i++ + "]", removed);
			}
		}
	}
}
