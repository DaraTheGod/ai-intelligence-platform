package com.aiplatform.sources;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import com.aiplatform.common.http.ExternalCallException;
import com.aiplatform.sources.SyncExceptions.SyncCancelledException;

/**
 * Handed to a {@link SyncJob} while it runs. It records progress and outcomes in {@code sync_runs}
 * immediately, so the owner can watch a long run (e.g. ~734 endpoint requests) while it happens.
 */
public class SyncContext {

	private final UUID runId;
	private final UUID sourceId;
	private final boolean dryRun;
	private final boolean forced;
	private final SyncRunRepository runs;
	private final AtomicInteger failures = new AtomicInteger();

	SyncContext(UUID runId, UUID sourceId, boolean dryRun, boolean forced, SyncRunRepository runs) {
		this.runId = runId;
		this.sourceId = sourceId;
		this.dryRun = dryRun;
		this.forced = forced;
		this.runs = runs;
	}

	public UUID runId() {
		return runId;
	}

	public UUID sourceId() {
		return sourceId;
	}

	/** Dry run: fetch and count only; write nothing to the catalogue (P-11). */
	public boolean dryRun() {
		return dryRun;
	}

	/** Forced: ignore "recently fetched" shortcuts and refetch everything. */
	public boolean forced() {
		return forced;
	}

	public void phase(String phase) {
		runs.setPhase(runId, phase);
	}

	public void total(int totalItems) {
		runs.setTotal(runId, totalItems);
	}

	/** Records the outcome of one successfully processed item. */
	public void processed(WriteOutcome outcome) {
		switch (outcome) {
			case INSERTED -> runs.countProcessed(runId, "inserted_count");
			case UPDATED, REMOVED -> runs.countProcessed(runId, "updated_count");
			case UNCHANGED, NONE -> runs.countProcessed(runId, "unchanged_count");
		}
	}

	/** One item failed; the run continues and will end as 'partially_succeeded'. */
	public void failed(String externalId, ExternalCallException e) {
		failed(externalId, e.errorCode(), e.httpStatus(), e.getMessage());
	}

	public void failed(String externalId, String errorCode, Integer httpStatus, String safeMessage) {
		failures.incrementAndGet();
		runs.addItem(runId, externalId, "failed", errorCode, httpStatus, safeMessage);
		runs.countProcessed(runId, "failed_count");
	}

	/** Deliberately not processed (e.g. excluded by the selection policy). Does not make the run partial. */
	public void skipped(String externalId, String code, String reason) {
		runs.addItem(runId, externalId, "skipped", code, null, reason);
		runs.countProcessed(runId, "skipped_count");
	}

	/** Something worth knowing that is not a failure (e.g. "Hugging Face repo not found"). */
	public void warning(String externalId, String code, Integer httpStatus, String message) {
		runs.addItem(runId, externalId, "warning", code, httpStatus, message);
	}

	/** Stores the dry-run summary (e.g. per-organization counts) for the owner to review. */
	public void dryRunReport(String reportJson) {
		runs.setDryRunReport(runId, reportJson);
	}

	/** Call between items. Throws if the owner asked to cancel this run. */
	public void throwIfCancelled() {
		if (Thread.currentThread().isInterrupted() || runs.isCancelRequested(runId)) {
			throw new SyncCancelledException();
		}
	}

	int failureCount() {
		return failures.get();
	}
}
