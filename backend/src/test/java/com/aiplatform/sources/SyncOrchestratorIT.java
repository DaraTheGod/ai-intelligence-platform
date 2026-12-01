package com.aiplatform.sources;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import com.aiplatform.common.http.ExternalCallException;
import com.aiplatform.sources.SyncExceptions.SyncAlreadyRunningException;
import com.aiplatform.sources.SyncExceptions.SyncNotAllowedException;
import com.aiplatform.sources.SyncExceptions.UnknownSourceException;
import com.aiplatform.sources.SyncExceptions.UnknownSyncJobException;
import com.aiplatform.sources.SyncRunRepository.SyncRun;
import com.aiplatform.support.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * The sync engine end to end, using small fake jobs (no network): background execution, status,
 * progress counts, partial failure, failure, cancellation, the one-active-run rule, refusal of
 * disabled sources (Artificial Analysis, P-3) and crash recovery.
 */
@IntegrationTest
@Import(SyncOrchestratorIT.FakeJobs.class)
class SyncOrchestratorIT {

	static CountDownLatch blockingStarted;
	static CountDownLatch blockingRelease;

	@TestConfiguration(proxyBeanMethods = false)
	static class FakeJobs {

		@Bean
		SyncJob okJob() {
			return job("openrouter", "test-ok", ctx -> {
				ctx.phase("items");
				ctx.total(3);
				ctx.processed(WriteOutcome.INSERTED);
				ctx.processed(WriteOutcome.UPDATED);
				ctx.processed(WriteOutcome.UNCHANGED);
			});
		}

		@Bean
		SyncJob partialJob() {
			return job("openrouter", "test-partial", ctx -> {
				ctx.total(3);
				ctx.processed(WriteOutcome.INSERTED);
				ctx.failed("x/broken", new ExternalCallException("HTTP_SERVER_ERROR", 503, "GET /x: HTTP 503 after 4 attempt(s)", null));
				ctx.skipped("x/excluded", "EXCLUDED_BY_POLICY", "quantized repository");
			});
		}

		@Bean
		SyncJob boomJob() {
			return job("openrouter", "test-boom", ctx -> {
				throw new ExternalCallException("NETWORK_ERROR", null, "GET /models: network error", null);
			});
		}

		@Bean
		SyncJob blockingJob() {
			return job("openrouter", "test-blocking", ctx -> {
				blockingStarted.countDown();
				while (!blockingRelease.await(20, TimeUnit.MILLISECONDS)) {
					ctx.throwIfCancelled();
				}
			});
		}

		@Bean
		SyncJob disabledSourceJob() {
			return job("artificial_analysis", "test-ok", ctx -> {
				throw new AssertionError("must never run");
			});
		}

		interface Body {
			void run(SyncContext ctx) throws Exception;
		}

		static SyncJob job(String source, String type, Body body) {
			return new SyncJob() {
				public String sourceKey() {
					return source;
				}

				public String jobType() {
					return type;
				}

				public void run(SyncContext context) throws Exception {
					body.run(context);
				}
			};
		}
	}

	@Autowired
	SyncOrchestrator orchestrator;

	@Autowired
	SyncRunRepository runs;

	@Autowired
	StaleRunRecovery recovery;

	@Autowired
	JdbcClient jdbc;

	@BeforeEach
	void clean() {
		jdbc.sql("TRUNCATE sync_run_items, sync_runs CASCADE").update();
		blockingStarted = new CountDownLatch(1);
		blockingRelease = new CountDownLatch(1);
	}

	private SyncRun awaitFinished(UUID runId) throws InterruptedException {
		long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
		while (System.nanoTime() < deadline) {
			SyncRun run = runs.findById(runId).orElseThrow();
			if (run.status().isFinished()) {
				return run;
			}
			Thread.sleep(25);
		}
		throw new AssertionError("Run " + runId + " did not finish in time");
	}

	@Test
	void successfulRunRecordsCountsAndProgress() throws Exception {
		SyncRun run = awaitFinished(orchestrator.start("openrouter", "test-ok", false, false));
		assertThat(run.status()).isEqualTo(SyncStatus.SUCCEEDED);
		assertThat(run.phase()).isEqualTo("items");
		assertThat(run.totalItems()).isEqualTo(3);
		assertThat(run.processedItems()).isEqualTo(3);
		assertThat(run.insertedCount()).isEqualTo(1);
		assertThat(run.updatedCount()).isEqualTo(1);
		assertThat(run.unchangedCount()).isEqualTo(1);
		assertThat(run.startedAt()).isNotNull();
		assertThat(run.finishedAt()).isAfterOrEqualTo(run.startedAt());
	}

	@Test
	void oneFailedItemMakesTheRunPartiallySucceededWithTheItemListed() throws Exception {
		UUID id = orchestrator.start("openrouter", "test-partial", false, false);
		SyncRun run = awaitFinished(id);
		assertThat(run.status()).isEqualTo(SyncStatus.PARTIALLY_SUCCEEDED);
		assertThat(run.failedCount()).isEqualTo(1);
		assertThat(run.skippedCount()).isEqualTo(1);
		assertThat(run.processedItems()).isEqualTo(3);
		assertThat(runs.findItems(id)).extracting(SyncRunRepository.SyncRunItem::errorCode)
			.containsExactly("HTTP_SERVER_ERROR", "EXCLUDED_BY_POLICY");
	}

	@Test
	void jobFailureEndsAsFailedWithASafeSummary() throws Exception {
		SyncRun run = awaitFinished(orchestrator.start("openrouter", "test-boom", false, false));
		assertThat(run.status()).isEqualTo(SyncStatus.FAILED);
		assertThat(run.errorSummary()).startsWith("NETWORK_ERROR");
	}

	@Test
	void secondStartOfARunningJobIsRefusedAndCancelStopsIt() throws Exception {
		UUID id = orchestrator.start("openrouter", "test-blocking", false, false);
		assertThat(blockingStarted.await(5, TimeUnit.SECONDS)).isTrue();

		assertThatThrownBy(() -> orchestrator.start("openrouter", "test-blocking", false, false))
			.isInstanceOf(SyncAlreadyRunningException.class);

		assertThat(orchestrator.requestCancel(id)).isTrue();
		SyncRun run = awaitFinished(id);
		assertThat(run.status()).isEqualTo(SyncStatus.CANCELLED);
		assertThat(orchestrator.requestCancel(id)).isFalse();   // already finished
	}

	@Test
	void dryRunAndForceFlagsAreRecorded() throws Exception {
		SyncRun run = awaitFinished(orchestrator.start("openrouter", "test-ok", true, true));
		assertThat(run.dryRun()).isTrue();
		assertThat(run.forced()).isTrue();
	}

	@Test
	void artificialAnalysisCanNeverBeSynced() {
		assertThatThrownBy(() -> orchestrator.start("artificial_analysis", "test-ok", false, false))
			.isInstanceOf(SyncNotAllowedException.class);
		assertThat(jdbc.sql("SELECT count(*) FROM sync_runs").query(Integer.class).single()).isZero();
	}

	@Test
	void unknownSourceOrJobIsRefused() {
		assertThatThrownBy(() -> orchestrator.start("nope", "test-ok", false, false)).isInstanceOf(UnknownSourceException.class);
		assertThatThrownBy(() -> orchestrator.start("openrouter", "nope", false, false)).isInstanceOf(UnknownSyncJobException.class);
	}

	@Test
	void runsLeftActiveByAStoppedApplicationAreMarkedFailedAtStartup() {
		UUID source = jdbc.sql("SELECT id FROM sources WHERE source_key = 'openrouter'").query(UUID.class).single();
		UUID stale = jdbc.sql("INSERT INTO sync_runs (source_id, job_type, status, started_at) VALUES (?, 'models', 'running', now()) RETURNING id")
			.param(source).query(UUID.class).single();

		recovery.recover();

		SyncRun run = runs.findById(stale).orElseThrow();
		assertThat(run.status()).isEqualTo(SyncStatus.FAILED);
		assertThat(run.errorSummary()).isEqualTo(StaleRunRecovery.SUMMARY);
	}
}
