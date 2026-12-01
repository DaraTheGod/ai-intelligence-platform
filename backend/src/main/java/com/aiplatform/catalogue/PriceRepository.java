package com.aiplatform.catalogue;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Exact prices with history ({@code endpoint_prices}, decision P-10).
 * For each (component, tier) of an endpoint there is at most one CURRENT row ({@code valid_to IS NULL}).
 * <ul>
 *   <li>Same raw value as the current row → nothing written.</li>
 *   <li>Different value → current row closed ({@code valid_to = now}) and a new current row added.</li>
 *   <li>Component no longer offered → current row closed.</li>
 * </ul>
 */
@Repository
public class PriceRepository {

	/** One price as stated by a source. {@code amount} is null when variable ("-1"). */
	public record PriceRow(String component, String componentRaw, String unit, BigDecimal amount, String rawValue,
			boolean variable, Long tierMinPromptTokens) {

		String key() {
			return componentRaw + "|" + (tierMinPromptTokens == null ? 0 : tierMinPromptTokens);
		}
	}

	private record Current(UUID id, String componentRaw, Long tier, String rawValue, String unit) {

		String key() {
			return componentRaw + "|" + (tier == null ? 0 : tier);
		}
	}

	private final JdbcClient jdbc;

	public PriceRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** @return true if any price row was added or closed */
	public boolean syncPrices(UUID endpointId, List<PriceRow> rows, UUID sourceRecordId, Instant now) {
		OffsetDateTime at = OffsetDateTime.ofInstant(now, ZoneOffset.UTC);
		List<Current> current = jdbc.sql("""
				SELECT id, component_raw, tier_min_prompt_tokens, raw_value, unit FROM endpoint_prices
				WHERE endpoint_id = ? AND valid_to IS NULL""")
			.param(endpointId)
			.query((rs, n) -> new Current(rs.getObject("id", UUID.class), rs.getString("component_raw"),
					(Long) rs.getObject("tier_min_prompt_tokens"), rs.getString("raw_value"), rs.getString("unit")))
			.list();
		boolean changed = false;
		Set<String> stated = new HashSet<>();
		for (PriceRow row : rows) {
			if (!stated.add(row.key())) {
				continue;   // same component twice in one payload: keep the first
			}
			Current existing = current.stream().filter(c -> c.key().equals(row.key())).findFirst().orElse(null);
			if (existing != null && existing.rawValue().equals(row.rawValue()) && Objects.equals(existing.unit(), row.unit())) {
				continue;   // unchanged
			}
			if (existing != null) {
				close(existing.id(), at);
			}
			jdbc.sql("""
					INSERT INTO endpoint_prices (endpoint_id, component, component_raw, unit, currency, amount, raw_value,
					    is_variable, tier_min_prompt_tokens, valid_from, source_record_id)
					VALUES (?, ?, ?, ?, 'USD', ?, ?, ?, ?, ?, ?)""")
				.params(endpointId, row.component(), row.componentRaw(), row.unit(), row.amount(), row.rawValue(),
						row.variable(), row.tierMinPromptTokens(), at, sourceRecordId)
				.update();
			changed = true;
		}
		for (Current c : current) {
			if (!stated.contains(c.key())) {
				close(c.id(), at);   // no longer offered
				changed = true;
			}
		}
		return changed;
	}

	private void close(UUID id, OffsetDateTime at) {
		// valid_to must be strictly after valid_from (DB CHECK), even if two syncs happen within the same instant.
		jdbc.sql("UPDATE endpoint_prices SET valid_to = GREATEST(?::timestamptz, valid_from + interval '1 microsecond') WHERE id = ?")
			.params(at, id).update();
	}
}
