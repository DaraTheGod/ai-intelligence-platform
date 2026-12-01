package com.aiplatform.sources;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import com.aiplatform.common.json.CanonicalJson;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Writes field-level provenance ({@code field_claims}): "this source, at this place in its payload,
 * at this time, says field F of entity E has value V".
 * <ul>
 *   <li>No current claim and a value → INSERTED.</li>
 *   <li>Current claim with the same value → UNCHANGED (nothing written).</li>
 *   <li>Current claim with a different value → old claim closed ({@code superseded_at}), new one added → UPDATED.</li>
 *   <li>Value now missing/null but a current claim exists → old claim closed → REMOVED (the value is now unknown).</li>
 * </ul>
 * Unknown values are never stored as JSON null: "unknown" means "no current claim".
 */
@Component
public class ClaimWriter {

	/** Which entity a claim is about. The type decides which foreign-key column is used. */
	public enum SubjectType {
		ORGANIZATION("organization", "organization_id"),
		PROVIDER("provider", "provider_id"),
		MODEL("model", "model_id"),
		MODEL_VARIANT("model_variant", "model_variant_id"),
		ENDPOINT("endpoint", "endpoint_id");

		final String db;
		final String column;

		SubjectType(String db, String column) {
			this.db = db;
			this.column = column;
		}
	}

	public record Subject(SubjectType type, UUID id) {
	}

	/** One claim to write. {@code value} may be null/JSON-null/missing, meaning "the source says nothing now". */
	public record Claim(Subject subject, String fieldKey, JsonNode value, UUID sourceId, UUID sourceRecordId,
			String sourcePath, Instant observedAt) {
	}

	private final JdbcClient jdbc;
	private final JsonMapper mapper;

	public ClaimWriter(JdbcClient jdbc, JsonMapper mapper) {
		this.jdbc = jdbc;
		this.mapper = mapper;
	}

	public WriteOutcome write(Claim c) {
		String col = c.subject().type().column;   // from the enum above, never from user input
		Optional<Current> current = jdbc.sql("SELECT id, value::text AS v, observed_at FROM field_claims"
				+ " WHERE subject_type = ? AND " + col + " = ? AND field_key = ? AND source_id = ? AND source_path = ?"
				+ " AND superseded_at IS NULL")
			.params(c.subject().type().db, c.subject().id(), c.fieldKey(), c.sourceId(), c.sourcePath())
			.query((rs, n) -> new Current(rs.getObject("id", UUID.class), rs.getString("v"),
					rs.getObject("observed_at", OffsetDateTime.class)))
			.optional();

		boolean hasValue = c.value() != null && !c.value().isNull() && !c.value().isMissingNode();
		OffsetDateTime observed = OffsetDateTime.ofInstant(c.observedAt(), ZoneOffset.UTC);

		if (!hasValue) {
			if (current.isEmpty()) {
				return WriteOutcome.NONE;
			}
			supersede(current.get(), observed);
			return WriteOutcome.REMOVED;
		}
		if (current.isPresent()) {
			JsonNode stored = mapper.readTree(current.get().valueJson());
			if (CanonicalJson.sameContent(stored, c.value())) {
				return WriteOutcome.UNCHANGED;
			}
			supersede(current.get(), observed);
		}
		jdbc.sql("INSERT INTO field_claims (subject_type, " + col + ", field_key, value, source_id, source_record_id,"
				+ " source_path, observed_at) VALUES (?, ?, ?, ?::jsonb, ?, ?, ?, ?)")
			.params(c.subject().type().db, c.subject().id(), c.fieldKey(), CanonicalJson.toCanonicalString(c.value()),
					c.sourceId(), c.sourceRecordId(), c.sourcePath(), observed)
			.update();
		return current.isPresent() ? WriteOutcome.UPDATED : WriteOutcome.INSERTED;
	}

	private void supersede(Current current, OffsetDateTime at) {
		// Never earlier than the claim's own observation time (database CHECK ck_field_claims_time_order).
		OffsetDateTime when = at.isBefore(current.observedAt()) ? current.observedAt() : at;
		jdbc.sql("UPDATE field_claims SET superseded_at = ? WHERE id = ?").params(when, current.id()).update();
	}

	private record Current(UUID id, String valueJson, OffsetDateTime observedAt) {
	}
}
