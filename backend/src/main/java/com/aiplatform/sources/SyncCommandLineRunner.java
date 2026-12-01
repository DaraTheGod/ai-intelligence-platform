package com.aiplatform.sources;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import com.aiplatform.sources.SyncRunRepository.SyncRun;
import com.aiplatform.sources.SyncRunRepository.SyncRunItem;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Runs sync jobs from the command line, one after another, printing progress, then exits.
 * Only active when {@code app.sync.cli-jobs} is given (otherwise the application starts normally).
 * <p>
 * Example (from the backend folder):
 * <pre>
 * java -jar target\platform-backend-0.0.1-SNAPSHOT.jar --spring.main.web-application-type=none
 *      --app.sync.cli-jobs=openrouter:providers,openrouter:models,openrouter:endpoints
 *      [--app.sync.cli-dry-run=true] [--app.sync.cli-force=true]
 * </pre>
 * Exit code 0 = all runs succeeded (or partially succeeded); 1 = a run failed or was refused.
 */
@Component
@ConditionalOnProperty(name = "app.sync.cli-jobs")
public class SyncCommandLineRunner implements ApplicationRunner {

	/** One requested job, parsed from "source:job". */
	record JobRef(String sourceKey, String jobType) {

		static List<JobRef> parseList(String value) {
			List<JobRef> refs = new ArrayList<>();
			for (String part : value.split(",")) {
				String p = part.strip().toLowerCase(Locale.ROOT);
				if (p.isEmpty()) {
					continue;
				}
				int colon = p.indexOf(':');
				if (colon <= 0 || colon == p.length() - 1) {
					throw new IllegalArgumentException("Expected 'source:job', got '" + part.strip() + "'");
				}
				refs.add(new JobRef(p.substring(0, colon), p.substring(colon + 1)));
			}
			if (refs.isEmpty()) {
				throw new IllegalArgumentException("No jobs given");
			}
			return refs;
		}
	}

	private final SyncOrchestrator orchestrator;
	private final SyncRunRepository runs;
	private final Environment env;
	private final ConfigurableApplicationContext context;

	public SyncCommandLineRunner(SyncOrchestrator orchestrator, SyncRunRepository runs, Environment env,
			ConfigurableApplicationContext context) {
		this.orchestrator = orchestrator;
		this.runs = runs;
		this.env = env;
		this.context = context;
	}

	@Override
	public void run(ApplicationArguments args) throws Exception {
		List<JobRef> jobs = JobRef.parseList(env.getRequiredProperty("app.sync.cli-jobs"));
		boolean dryRun = env.getProperty("app.sync.cli-dry-run", Boolean.class, false);
		boolean force = env.getProperty("app.sync.cli-force", Boolean.class, false);
		boolean allOk = true;
		for (JobRef job : jobs) {
			say("=== %s/%s%s%s ===", job.sourceKey(), job.jobType(), dryRun ? " (DRY RUN: nothing written)" : "",
					force ? " (forced)" : "");
			UUID id;
			try {
				id = orchestrator.start(job.sourceKey(), job.jobType(), dryRun, force);
			}
			catch (RuntimeException e) {
				say("REFUSED: %s", e.getMessage());
				allOk = false;
				break;
			}
			SyncRun r = waitAndReport(id);
			if (r.status() == SyncStatus.FAILED || r.status() == SyncStatus.CANCELLED) {
				allOk = false;
				break;   // later jobs depend on earlier ones (models before endpoints)
			}
		}
		int code = allOk ? 0 : 1;
		say("Done (exit code %d).", code);
		System.exit(SpringApplication.exit(context, () -> code));
	}

	private SyncRun waitAndReport(UUID id) throws InterruptedException {
		String last = "";
		SyncRun r;
		while (true) {
			r = runs.findById(id).orElseThrow();
			String line = String.format("%-20s %-60s %s/%s  new=%d changed=%d unchanged=%d failed=%d skipped=%d",
					r.status().db(), r.phase() == null ? "" : r.phase(), r.processedItems(),
					r.totalItems() == null ? "?" : r.totalItems(), r.insertedCount(), r.updatedCount(), r.unchangedCount(),
					r.failedCount(), r.skippedCount());
			if (!line.equals(last)) {
				say("%s", line);
				last = line;
			}
			if (r.status().isFinished()) {
				break;
			}
			Thread.sleep(2000);
		}
		if (r.errorSummary() != null) {
			say("Summary: %s", r.errorSummary());
		}
		if (r.dryRunReport() != null) {
			say("Dry-run report: %s", r.dryRunReport());
		}
		List<SyncRunItem> items = runs.findItems(id);
		if (!items.isEmpty()) {
			say("Problems/notes (%d):", items.size());
			items.stream().limit(25).forEach(i -> say("  [%s] %s %s: %s", i.outcome(), i.errorCode(),
					i.externalId() == null ? "" : i.externalId(), i.message()));
			if (items.size() > 25) {
				say("  ... %d more (see table sync_run_items, run %s)", items.size() - 25, id);
			}
		}
		say("Run id: %s", id);
		return r;
	}

	private static void say(String format, Object... args) {
		System.out.println(String.format(format, args));
	}
}
