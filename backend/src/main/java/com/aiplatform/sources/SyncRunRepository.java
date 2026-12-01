package com.aiplatform.sources;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Reads and writes {@code sync_runs} and {@code sync_run_items}. */
@Repository
public class SyncRunRepository {

	/** A snapshot of one run (what the admin API will show). */
	public record SyncRun(UUID id, UUID sourceId, String jobType, SyncStatus status, boolean dryRun, boolean forced,
			boolean cancelRequested, String phase, Integer totalItems, int processedItems, int insertedCount,
			int updatedCount, int unchangedCount, int failedCount, int skippedCount, String errorSummary,
			String dryRunReport, Instant requestedAt, Instant startedAt, Instant finishedAt) {
	}

	/** One recorded problem of a run. */
	public record SyncRunItem(String externalId, String outcome, String errorCode, Integer httpStatus, String message) {
	}

	private static final int MAX_MESSAGE = 2000;

	private final JdbcClient jdbc;
	private final Clock clock;

	public SyncRunRepository(JdbcClient jdbc, Clock clock) {
		this.jdbc = jdbc;
		this.clock = clock;
	}

	/**
	 * Creates a queued run. Throws {@link DuplicateKeyException} when the same (source, job) is already
	 * queued or running: the partial unique index {@code ux_sync_runs_one_active} guarantees this.
	 */
	public UUID createQueued(UUID sourceId, String jobType, boolean dryRun, boolean forced) {
		return jdbc.sql("""
				INSERT INTO sync_runs (source_id, job_type, status, dry_run, forced, requested_at)
				VALUES (?, ?, 'queued', ?, ?, ?) RETURNING id""")
			.params(sourceId, jobType, dryRun, forced, now())
			.query(UUID.class).single();
	}

	public void markRunning(UUID runId) {
		jdbc.sql("UPDATE sync_runs SET status = 'running', started_at = ? WHERE id = ? AND status = 'queued'")
			.params(now(), runId).update();
	}

	public void setPhase(UUID runId, String phase) {
		jdbc.sql("UPDATE sync_runs SET phase = ? WHERE id = ?").params(phase, runId).update();
	}

	public void setTotal(UUID runId, int total) {
		jdbc.sql("UPDATE sync_runs SET total_items = ? WHERE id = ?").params(total, runId).update();
	}

	/** Adds one processed item and increments the matching counter in a single statement. */
	public void countProcessed(UUID runId, String counterColumn) {
		if (!List.of("inserted_count", "updated_count", "unchanged_count", "failed_count", "skipped_count")
			.contains(counterColumn)) {
			throw new IllegalArgumentException("Unknown counter " + counterColumn);
		}
		jdbc.sql("UPDATE sync_runs SET processed_items = processed_items + 1, " + counterColumn + " = "
				+ counterColumn + " + 1 WHERE id = ?").param(runId).update();
	}

	public void addItem(UUID runId, String externalId, String outcome, String errorCode, Integer httpStatus, String message) {
		jdbc.sql("""
				INSERT INTO sync_run_items (sync_run_id, external_id, outcome, error_code, http_status, message)
				VALUES (?, ?, ?, ?, ?, ?)""")
			.params(runId, externalId, outcome, errorCode, httpStatus, truncate(message)).update();
	}

	public void setDryRunReport(UUID runId, String reportJson) {
		jdbc.sql("UPDATE sync_runs SET dry_run_report = ?::jsonb WHERE id = ?").params(reportJson, runId).update();
	}

	public void finish(UUID runId, SyncStatus status, String errorSummary) {
		if (!status.isFinished()) {
			throw new IllegalArgumentException("Not a final status: " + status);
		}
		OffsetDateTime now = now();
		// GREATEST(...): the application clock and the database clock can differ by milliseconds;
		// a finish time must never be earlier than the start time (CHECK ck_sync_runs_time_order).
		jdbc.sql("""
				UPDATE sync_runs
				SET status = ?, started_at = COALESCE(started_at, ?),
				    finished_at = GREATEST(?::timestamptz, COALESCE(started_at, ?::timestamptz)), error_summary = ?
				WHERE id = ?""")
			.params(status.db(), now, now, now, truncate(errorSummary), runId).update();
	}

	/** @return true if the run was active and is now flagged for cancellation */
	public boolean requestCancel(UUID runId) {
		return jdbc.sql("UPDATE sync_runs SET cancel_requested = true WHERE id = ? AND status IN ('queued', 'running')")
			.param(runId).update() == 1;
	}

	public boolean isCancelRequested(UUID runId) {
		return jdbc.sql("SELECT cancel_requested FROM sync_runs WHERE id = ?").param(runId)
			.query(Boolean.class).optional().orElse(false);
	}

	/** Marks runs left 'queued'/'running' by a stopped application as failed. Returns how many. */
	public int failInterruptedRuns(String summary) {
		OffsetDateTime now = now();
		return jdbc.sql("""
				UPDATE sync_runs
				SET status = 'failed', started_at = COALESCE(started_at, requested_at),
				    finished_at = GREATEST(?::timestamptz, COALESCE(started_at, requested_at)), error_summary = ?
				WHERE status IN ('queued', 'running')""")
			.params(now, summary).update();
	}

	public Optional<SyncRun> findById(UUID runId) {
		return jdbc.sql("SELECT * FROM sync_runs WHERE id = ?").param(runId)
			.query((rs, n) -> new SyncRun(
					rs.getObject("id", UUID.class), rs.getObject("source_id", UUID.class), rs.getString("job_type"),
					SyncStatus.fromDb(rs.getString("status")), rs.getBoolean("dry_run"), rs.getBoolean("forced"),
					rs.getBoolean("cancel_requested"), rs.getString("phase"), (Integer) rs.getObject("total_items"),
					rs.getInt("processed_items"), rs.getInt("inserted_count"), rs.getInt("updated_count"),
					rs.getInt("unchanged_count"), rs.getInt("failed_count"), rs.getInt("skipped_count"),
					rs.getString("error_summary"), rs.getString("dry_run_report"),
					instant(rs.getObject("requested_at", OffsetDateTime.class)),
					instant(rs.getObject("started_at", OffsetDateTime.class)),
					instant(rs.getObject("finished_at", OffsetDateTime.class))))
			.optional();
	}

	public List<SyncRunItem> findItems(UUID runId) {
		return jdbc.sql("""
				SELECT external_id, outcome, error_code, http_status, message
				FROM sync_run_items WHERE sync_run_id = ? ORDER BY id""")
			.param(runId)
			.query((rs, n) -> new SyncRunItem(rs.getString("external_id"), rs.getString("outcome"),
					rs.getString("error_code"), (Integer) rs.getObject("http_status"), rs.getString("message")))
			.list();
	}

	private OffsetDateTime now() {
		return OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
	}

	private static Instant instant(OffsetDateTime t) {
		return t == null ? null : t.toInstant();
	}

	private static String truncate(String s) {
		return s == null || s.length() <= MAX_MESSAGE ? s : s.substring(0, MAX_MESSAGE - 1) + "…";
	}
}
