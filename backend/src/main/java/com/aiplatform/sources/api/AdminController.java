package com.aiplatform.sources.api;

import java.net.URI;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.aiplatform.common.api.ApiErrors.BadRequestException;
import com.aiplatform.common.api.ApiErrors.NotFoundException;
import com.aiplatform.common.api.PageResponse;
import com.aiplatform.identity.ModelMergeService;
import com.aiplatform.sources.SyncOrchestrator;
import com.aiplatform.sources.SyncRunRepository;
import com.aiplatform.sources.SyncRunRepository.SyncRun;
import com.aiplatform.sources.SyncRunRepository.SyncRunItem;
import com.aiplatform.sources.SyncStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Admin API (slice 10). Every route needs the local admin login from .env (SecurityConfig, P-7).
 * <ul>
 *   <li>Sources and sync runs: start (202 + run id), watch progress and problems, cancel.</li>
 *   <li>Identity review (P-12): list candidates, confirm (owner-confirmed merge) or reject.</li>
 * </ul>
 * Hugging Face imports remain refused by the job itself unless app.sources.huggingface.import-approved=true.
 */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminController {

	public record AdminSource(String key, String displayName, String sourceType, String reuseStatus, boolean syncEnabled,
			String officialDocsUrl, String termsUrl, String attribution, String lastReviewedAt, String notes) {
	}

	public record RunStarted(UUID runId, String status, String location) {
	}

	public record Candidate(UUID id, String status, String reason, UUID modelAId, String modelASlug, UUID modelBId,
			String modelBSlug, JsonNode evidence, OffsetDateTime createdAt, OffsetDateTime decidedAt, String decidedBy,
			String decisionNote) {
	}

	/** Optional body for confirm/reject. */
	public record Decision(String note) {
	}

	private final SyncOrchestrator orchestrator;
	private final SyncRunRepository runs;
	private final ModelMergeService merges;
	private final JdbcClient jdbc;
	private final JsonMapper mapper;

	public AdminController(SyncOrchestrator orchestrator, SyncRunRepository runs, ModelMergeService merges, JdbcClient jdbc,
			JsonMapper mapper) {
		this.orchestrator = orchestrator;
		this.runs = runs;
		this.merges = merges;
		this.jdbc = jdbc;
		this.mapper = mapper;
	}

	// ------------------------------------------------------------------ sources and runs

	@GetMapping("/sources")
	public List<AdminSource> sources() {
		return jdbc.sql("""
				SELECT source_key, display_name, source_type, reuse_status, sync_enabled, official_docs_url, terms_url,
				       attribution_text, last_reviewed_at::text, notes FROM sources ORDER BY source_key""")
			.query((rs, n) -> new AdminSource(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
					rs.getBoolean(5), rs.getString(6), rs.getString(7), rs.getString(8), rs.getString(9), rs.getString(10)))
			.list();
	}

	@GetMapping("/jobs")
	public List<String> jobs() {
		return orchestrator.availableJobs();
	}

	@PostMapping("/sources/{source}/jobs/{job}/runs")
	public ResponseEntity<RunStarted> start(@PathVariable String source, @PathVariable String job,
			@RequestParam(defaultValue = "false") boolean dryRun, @RequestParam(defaultValue = "false") boolean force) {
		UUID id = orchestrator.start(source, job, dryRun, force);
		String location = "/api/v1/admin/sync-runs/" + id;
		return ResponseEntity.accepted().location(URI.create(location)).body(new RunStarted(id, "queued", location));
	}

	@GetMapping("/sync-runs")
	public PageResponse<SyncRun> listRuns(@RequestParam(required = false) String source,
			@RequestParam(required = false) String status, @RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "20") int size) {
		PageResponse.check(page, size);
		List<String> where = new ArrayList<>();
		List<Object> params = new ArrayList<>();
		if (source != null) {
			where.add("source_id = (SELECT id FROM sources WHERE source_key = ?)");
			params.add(source);
		}
		if (status != null) {
			try {
				SyncStatus.fromDb(status);
			}
			catch (IllegalArgumentException e) {
				throw new BadRequestException("status must be one of queued, running, succeeded, partially_succeeded, failed, cancelled");
			}
			where.add("status = ?");
			params.add(status);
		}
		String whereSql = where.isEmpty() ? "" : " WHERE " + String.join(" AND ", where);
		long total = jdbc.sql("SELECT count(*) FROM sync_runs" + whereSql).params(params).query(Long.class).single();
		List<Object> p2 = new ArrayList<>(params);
		p2.add(size);
		p2.add((long) page * size);
		List<UUID> ids = jdbc.sql("SELECT id FROM sync_runs" + whereSql + " ORDER BY requested_at DESC LIMIT ? OFFSET ?")
			.params(p2).query(UUID.class).list();
		return PageResponse.of(ids.stream().map(i -> runs.findById(i).orElseThrow()).toList(), page, size, total);
	}

	@GetMapping("/sync-runs/{id}")
	public SyncRun run(@PathVariable UUID id) {
		return runs.findById(id).orElseThrow(() -> new NotFoundException("Sync run"));
	}

	@GetMapping("/sync-runs/{id}/items")
	public List<SyncRunItem> runItems(@PathVariable UUID id) {
		run(id);
		return runs.findItems(id);
	}

	@PostMapping("/sync-runs/{id}/cancel")
	public ResponseEntity<SyncRun> cancel(@PathVariable UUID id) {
		run(id);
		orchestrator.requestCancel(id);   // no effect if already finished; the response shows the current state
		return ResponseEntity.accepted().body(run(id));
	}

	// ------------------------------------------------------------------ identity review (P-12)

	@GetMapping("/identity-candidates")
	public List<Candidate> candidates(@RequestParam(defaultValue = "pending") String status) {
		if (!List.of("pending", "confirmed", "rejected", "all").contains(status)) {
			throw new BadRequestException("status must be one of pending, confirmed, rejected, all");
		}
		return jdbc.sql("""
				SELECT c.id, c.status, c.reason, c.model_a_id, a.slug, c.model_b_id, b.slug, c.evidence::text, c.created_at,
				       c.decided_at, c.decided_by, c.decision_note
				FROM identity_match_candidates c JOIN models a ON a.id = c.model_a_id JOIN models b ON b.id = c.model_b_id
				WHERE ? = 'all' OR c.status = ? ORDER BY c.created_at, c.id""")
			.params(status, status)
			.query((rs, n) -> new Candidate(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getObject(4, UUID.class),
					rs.getString(5), rs.getObject(6, UUID.class), rs.getString(7), mapper.readTree(rs.getString(8)),
					rs.getObject(9, OffsetDateTime.class), rs.getObject(10, OffsetDateTime.class), rs.getString(11), rs.getString(12)))
			.list();
	}

	@PostMapping("/identity-candidates/{id}/confirm")
	public ModelMergeService.MergeResult confirm(@PathVariable UUID id, @RequestBody(required = false) Decision body) {
		return merges.confirm(id, "owner", body == null ? null : body.note());
	}

	@PostMapping("/identity-candidates/{id}/reject")
	public ResponseEntity<Void> reject(@PathVariable UUID id, @RequestBody(required = false) Decision body) {
		merges.reject(id, "owner", body == null ? null : body.note());
		return ResponseEntity.noContent().build();
	}
}
