package com.aiplatform.sources;

import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Reads the source registry (table {@code sources}). */
@Repository
public class SourceRepository {

	/** The parts of a source the sync engine needs. */
	public record SourceInfo(UUID id, String sourceKey, String displayName, String reuseStatus, boolean syncEnabled) {
	}

	private final JdbcClient jdbc;

	public SourceRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public Optional<SourceInfo> findByKey(String sourceKey) {
		return jdbc.sql("""
				SELECT id, source_key, display_name, reuse_status, sync_enabled
				FROM sources WHERE source_key = ?""")
			.param(sourceKey)
			.query((rs, n) -> new SourceInfo(rs.getObject("id", UUID.class), rs.getString("source_key"),
					rs.getString("display_name"), rs.getString("reuse_status"), rs.getBoolean("sync_enabled")))
			.optional();
	}

	public UUID requireId(String sourceKey) {
		return findByKey(sourceKey).map(SourceInfo::id)
			.orElseThrow(() -> new IllegalStateException("Unknown source: " + sourceKey));
	}
}
