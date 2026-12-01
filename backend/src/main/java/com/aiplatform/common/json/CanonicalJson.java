package com.aiplatform.common.json;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Produces a canonical text form of JSON (object keys sorted, no whitespace) and its SHA-256 fingerprint.
 * <p>
 * Why: a source may send the same data with keys in a different order. Canonical form makes the
 * fingerprint depend only on the content, so "same content" is reliably detected as unchanged
 * and a repeated sync writes nothing (idempotency).
 */
public final class CanonicalJson {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();
	private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

	private CanonicalJson() {
	}

	/** Canonical compact JSON text. */
	public static String toCanonicalString(JsonNode node) {
		return MAPPER.writeValueAsString(sorted(node));
	}

	/** Lowercase hex SHA-256 of the canonical text (64 characters). */
	public static String sha256(JsonNode node) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			byte[] hash = digest.digest(toCanonicalString(node).getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(hash);
		}
		catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256 not available", e);
		}
	}

	/** True when both values have the same canonical content (key order ignored). */
	public static boolean sameContent(JsonNode a, JsonNode b) {
		return toCanonicalString(a).equals(toCanonicalString(b));
	}

	private static JsonNode sorted(JsonNode node) {
		if (node == null) {
			return NODES.nullNode();
		}
		if (node.isObject()) {
			List<Map.Entry<String, JsonNode>> entries = new ArrayList<>(node.properties());
			entries.sort(Map.Entry.comparingByKey());
			ObjectNode out = NODES.objectNode();
			for (Map.Entry<String, JsonNode> e : entries) {
				out.set(e.getKey(), sorted(e.getValue()));
			}
			return out;
		}
		if (node.isArray()) {
			ArrayNode out = NODES.arrayNode();
			for (JsonNode child : node.values()) {
				out.add(sorted(child));
			}
			return out;
		}
		return node;
	}
}
