package com.aiplatform.sources;

/**
 * One kind of synchronization, e.g. OpenRouter "models" or Hugging Face "models".
 * Each implementation is a Spring bean; the {@link SyncOrchestrator} finds it by (sourceKey, jobType).
 * <p>
 * Rules for implementations:
 * <ul>
 *   <li>Report every item through the {@link SyncContext} (inserted / updated / unchanged / failed / skipped).</li>
 *   <li>Call {@link SyncContext#throwIfCancelled()} between items.</li>
 *   <li>One bad item must not stop the run: record it with {@link SyncContext#failed} and continue.</li>
 *   <li>If {@link SyncContext#dryRun()} is true: fetch and count, but write nothing to the catalogue.</li>
 *   <li>Store raw payloads only through {@link SourceRecordWriter} (it always sanitizes, P-3).</li>
 * </ul>
 */
public interface SyncJob {

	/** e.g. "openrouter" (must exist in the {@code sources} table). */
	String sourceKey();

	/** e.g. "models", "endpoints" (lowercase letters, digits, '-' or '_'). */
	String jobType();

	void run(SyncContext context) throws Exception;
}
