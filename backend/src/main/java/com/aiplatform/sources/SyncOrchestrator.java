package com.aiplatform.sources;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.aiplatform.common.http.ExternalCallException;
import com.aiplatform.sources.SourceRepository.SourceInfo;
import com.aiplatform.sources.SyncExceptions.SyncAlreadyRunningException;
import com.aiplatform.sources.SyncExceptions.SyncCancelledException;
import com.aiplatform.sources.SyncExceptions.SyncNotAllowedException;
import com.aiplatform.sources.SyncExceptions.UnknownSourceException;
import com.aiplatform.sources.SyncExceptions.UnknownSyncJobException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

/**
 * Starts sync jobs in the background and records how they end.
 * <ol>
 *   <li>{@link #start}: checks the source may be synced, creates a 'queued' run (the database refuses a
 *       second active run of the same job), hands the job to a background thread and returns the run ID.</li>
 *   <li>The background thread marks the run 'running', executes the job, and finishes it as
 *       succeeded / partially_succeeded / failed / cancelled.</li>
 * </ol>
 */
@Service
public class SyncOrchestrator {

	private static final Logger log = LoggerFactory.getLogger(SyncOrchestrator.class);

	private final SourceRepository sources;
	private final SyncRunRepository runs;
	private final TaskExecutor executor;
	private final Map<String, SyncJob> jobs = new HashMap<>();

	public SyncOrchestrator(SourceRepository sources, SyncRunRepository runs, List<SyncJob> jobBeans,
			@Qualifier("syncExecutor") TaskExecutor executor) {
		this.sources = sources;
		this.runs = runs;
		this.executor = executor;
		for (SyncJob job : jobBeans) {
			SyncJob previous = jobs.put(key(job.sourceKey(), job.jobType()), job);
			if (previous != null) {
				throw new IllegalStateException("Two sync jobs registered for " + key(job.sourceKey(), job.jobType()));
			}
		}
	}

	/** @return the ID of the new run (it continues in the background) */
	public UUID start(String sourceKey, String jobType, boolean dryRun, boolean forced) {
		SourceInfo source = sources.findByKey(sourceKey).orElseThrow(() -> new UnknownSourceException(sourceKey));
		if (!source.syncEnabled()) {
			throw new SyncNotAllowedException(sourceKey);
		}
		SyncJob job = jobs.get(key(sourceKey, jobType));
		if (job == null) {
			throw new UnknownSyncJobException(sourceKey, jobType);
		}
		UUID runId;
		try {
			runId = runs.createQueued(source.id(), jobType, dryRun, forced);
		}
		catch (DuplicateKeyException e) {
			throw new SyncAlreadyRunningException(sourceKey, jobType);
		}
		try {
			executor.execute(() -> execute(job, runId, source.id(), dryRun, forced));
		}
		catch (TaskRejectedException e) {
			runs.finish(runId, SyncStatus.FAILED, "Could not start: background executor is busy");
			throw e;
		}
		log.info("Sync run {} queued: {}/{} (dryRun={}, forced={})", runId, sourceKey, jobType, dryRun, forced);
		return runId;
	}

	/** @return true if the run was active and has been asked to stop after its current item */
	public boolean requestCancel(UUID runId) {
		return runs.requestCancel(runId);
	}

	/** Which (source, job) pairs exist, e.g. "openrouter/models". */
	public List<String> availableJobs() {
		return jobs.keySet().stream().sorted().toList();
	}

	void execute(SyncJob job, UUID runId, UUID sourceId, boolean dryRun, boolean forced) {
		String name = key(job.sourceKey(), job.jobType());
		SyncContext context = new SyncContext(runId, sourceId, dryRun, forced, runs);
		try {
			runs.markRunning(runId);
			log.info("Sync run {} started: {}", runId, name);
			job.run(context);
			SyncStatus status = context.failureCount() > 0 ? SyncStatus.PARTIALLY_SUCCEEDED : SyncStatus.SUCCEEDED;
			runs.finish(runId, status, context.failureCount() > 0
					? context.failureCount() + " item(s) failed; see run items" : null);
			log.info("Sync run {} finished: {} ({})", runId, name, status.db());
		}
		catch (SyncCancelledException e) {
			runs.finish(runId, SyncStatus.CANCELLED, "Cancelled by owner request");
			log.info("Sync run {} cancelled: {}", runId, name);
		}
		catch (SyncExceptions.SyncPreconditionException e) {
			runs.finish(runId, SyncStatus.FAILED, "NOT_ALLOWED_YET: " + e.getMessage());
			log.info("Sync run {} refused by its precondition: {}: {}", runId, name, e.getMessage());
		}
		catch (ExternalCallException e) {
			runs.finish(runId, SyncStatus.FAILED, e.errorCode() + ": " + e.getMessage());
			log.warn("Sync run {} failed: {}: {}", runId, name, e.getMessage());
		}
		catch (Exception e) {
			// Only the exception type goes into the stored summary; details stay in the server log.
			runs.finish(runId, SyncStatus.FAILED, "Unexpected error (" + e.getClass().getSimpleName() + "); see server log");
			log.error("Sync run {} failed unexpectedly: {}", runId, name, e);
		}
	}

	private static String key(String sourceKey, String jobType) {
		return sourceKey + "/" + jobType;
	}
}
