package com.aiplatform.sources;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * At startup, any run still marked 'queued' or 'running' belongs to a previous application process
 * that stopped (crash, restart, computer shutdown). Such runs can never finish, so they are marked
 * 'failed' with an explanation. This also frees the "one active run per job" rule for new runs.
 */
@Component
public class StaleRunRecovery {

	static final String SUMMARY = "Interrupted: the application stopped while this run was active";
	private static final Logger log = LoggerFactory.getLogger(StaleRunRecovery.class);

	private final SyncRunRepository runs;

	public StaleRunRecovery(SyncRunRepository runs) {
		this.runs = runs;
	}

	@EventListener(ApplicationReadyEvent.class)
	public void recover() {
		int recovered = runs.failInterruptedRuns(SUMMARY);
		if (recovered > 0) {
			log.warn("Marked {} interrupted sync run(s) as failed", recovered);
		}
	}
}
