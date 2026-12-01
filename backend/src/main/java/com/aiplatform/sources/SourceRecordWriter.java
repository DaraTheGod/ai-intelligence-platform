package com.aiplatform.sources;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import com.aiplatform.common.json.CanonicalJson;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * The ONLY way raw source payloads are stored ({@code source_records}).
 * <ol>
 *   <li>Always sanitizes first (removes benchmarks / Artificial Analysis data, P-3), so no job can forget.</li>
 *   <li>Computes a SHA-256 fingerprint of the canonical JSON.</li>
 *   <li>Same fingerprint as stored → UNCHANGED (only "last retrieved" time and run are refreshed).
 *       Different → UPDATED. Not stored yet → INSERTED.</li>
 * </ol>
 */
@Component
public class SourceRecordWriter {

	/** Everything needed to store one external item. */
	public record SourceRecordInput(UUID sourceId, String recordType, String externalId, String sourceUrl,
			JsonNode payload, Instant retrievedAt, Instant sourceUpdatedAt, int normalizationVersion, UUID syncRunId) {
	}

	public record StoredRecord(UUID id, WriteOutcome outcome, String payloadHash) {
	}

	private static final Logger log = LoggerFactory.getLogger(SourceRecordWriter.class);

	private final JdbcClient jdbc;

	public SourceRecordWriter(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public StoredRecord upsert(SourceRecordInput in) {
		PayloadSanitizer.Sanitized sanitized = PayloadSanitizer.sanitize(in.payload());
		if (!sanitized.removedPaths().isEmpty()) {
			log.debug("Removed {} forbidden field(s) from {} {}", sanitized.removedPaths().size(), in.recordType(), in.externalId());
		}
		String json = CanonicalJson.toCanonicalString(sanitized.payload());
		String hash = CanonicalJson.sha256(sanitized.payload());
		String normalized = normalize(in.externalId());

		Optional<Existing> existing = jdbc.sql("""
				SELECT id, payload_hash FROM source_records
				WHERE source_id = ? AND record_type = ? AND external_id_normalized = ?""")
			.params(in.sourceId(), in.recordType(), normalized)
			.query((rs, n) -> new Existing(rs.getObject("id", UUID.class), rs.getString("payload_hash")))
			.optional();

		OffsetDateTime retrieved = utc(in.retrievedAt());
		if (existing.isEmpty()) {
			UUID id = jdbc.sql("""
					INSERT INTO source_records (source_id, record_type, external_id, external_id_normalized, source_url,
					    retrieved_at, first_retrieved_at, source_updated_at, raw_payload, payload_hash,
					    normalization_version, last_sync_run_id)
					VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?, ?) RETURNING id""")
				.params(in.sourceId(), in.recordType(), in.externalId(), normalized, in.sourceUrl(), retrieved, retrieved,
						utc(in.sourceUpdatedAt()), json, hash, in.normalizationVersion(), in.syncRunId())
				.query(UUID.class).single();
			return new StoredRecord(id, WriteOutcome.INSERTED, hash);
		}
		Existing row = existing.get();
		if (row.hash().equals(hash)) {
			jdbc.sql("UPDATE source_records SET retrieved_at = ?, last_sync_run_id = ? WHERE id = ?")
				.params(retrieved, in.syncRunId(), row.id()).update();
			return new StoredRecord(row.id(), WriteOutcome.UNCHANGED, hash);
		}
		jdbc.sql("""
				UPDATE source_records
				SET external_id = ?, source_url = ?, retrieved_at = ?, source_updated_at = ?, raw_payload = ?::jsonb,
				    payload_hash = ?, normalization_version = ?, last_sync_run_id = ?
				WHERE id = ?""")
			.params(in.externalId(), in.sourceUrl(), retrieved, utc(in.sourceUpdatedAt()), json, hash,
					in.normalizationVersion(), in.syncRunId(), row.id())
			.update();
		return new StoredRecord(row.id(), WriteOutcome.UPDATED, hash);
	}

	/**
	 * Dry run: what {@link #upsert} WOULD do, without writing anything (INSERTED / UPDATED / UNCHANGED).
	 */
	public WriteOutcome preview(UUID sourceId, String recordType, String externalId, JsonNode payload) {
		String hash = CanonicalJson.sha256(PayloadSanitizer.sanitize(payload).payload());
		return jdbc.sql("""
				SELECT payload_hash FROM source_records
				WHERE source_id = ? AND record_type = ? AND external_id_normalized = ?""")
			.params(sourceId, recordType, normalize(externalId))
			.query(String.class).optional()
			.map(stored -> stored.equals(hash) ? WriteOutcome.UNCHANGED : WriteOutcome.UPDATED)
			.orElse(WriteOutcome.INSERTED);
	}

	/** Links a stored record to the external identifier it describes (set during identity resolution). */
	public void linkExternalId(UUID sourceRecordId, UUID externalIdId) {
		jdbc.sql("UPDATE source_records SET external_ref_id = ? WHERE id = ?").params(externalIdId, sourceRecordId).update();
	}

	/** The same normalization the database CHECK requires: trimmed and lowercased. */
	public static String normalize(String externalId) {
		return externalId.strip().toLowerCase(Locale.ROOT);
	}

	private record Existing(UUID id, String hash) {
	}

	private static OffsetDateTime utc(Instant t) {
		return t == null ? null : OffsetDateTime.ofInstant(t, ZoneOffset.UTC);
	}
}
