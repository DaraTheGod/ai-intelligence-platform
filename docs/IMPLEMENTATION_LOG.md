# Implementation Log

Claude Code should update this file after every approved implementation task.

## Status
- Phase: 1, Data Foundation (plan revision 2 approved 2026-12-01)
- Implementation: slices 1–3 of 11 complete (foundation, schema, sync engine). Schema approved.
- Last updated: 2026-12-01

## Completed
- Initial product concept and scope documented.
- Initial architecture and technology direction documented.
- Initial conceptual database model documented.
- Initial roadmap and quality requirements documented.

## 2026-12-01: Phase 0 planning review (prompt 00)
- Read CLAUDE.md, README, all docs, prompts, and templates.
- Verified official docs and terms for OpenRouter, Hugging Face Hub, Artificial Analysis, LiveBench, LMArena, Ragas, DeepEval, lm-eval and Inspect AI. Results are in `SOURCE_REVIEW_LOG.md`.
- Added proposed decisions P-1 to P-10 to `DECISIONS.md`. They await approval.
- Checked local environment: Docker 29.9, Compose v5.6, Node 26.4, Python 3.13.5, Git 2.53, psql 18.6, GPU RTX 3050 Laptop (4 GB). **No Java JDK found.**
- Wrote the full Phase 0 plan to `docs/PHASE_0_PLAN.md`.
- No application code written.

## 2026-12-01: Approvals and Phase 1 planning
- Owner approved P-1, P-2, P-3, P-6, the $0 budget, anonymous GET sampling and the JDK install. Recorded in `DECISIONS.md`.
- Installed Temurin JDK 21.0.13.1 via `winget install --id EclipseAdoptium.Temurin.21.JDK --exact`. Verified `java -version`, `javac -version` and `JAVA_HOME`.
- Made 6 free anonymous GETs, stored outside the repo:
  - OpenRouter models (472 text / 734 all), providers (124), one endpoints list
  - Hugging Face: one model
  - Findings are in `docs/PHASE_1_PLAN.md` §1.
- Wrote `docs/PHASE_1_PLAN.md`. It awaits approval. No application code written.

## 2026-12-01: Round-2 decisions and Phase 1 plan revision 2
- Recorded the owner's round-2 decisions (items 18–28) in `DECISIONS.md`:
  - all 734 OpenRouter models
  - local Git; `com.aiplatform`
  - P-7, P-8, P-10
  - Maven + plain SQL
  - Hugging Face as a second model source
  - no Docker
  - secrets only in `.env`
- New proposals P-11 (Hugging Face allow-list), P-12 (identity rules) and P-13 (local test database).
- Verified:
  - Spring Boot 4.1 supports Java 17–26 (official docs); latest patch 4.1.3.
  - Hugging Face list API, cursor pagination and rate-limit headers, using 2 more anonymous GETs.
- Local check:
  - PostgreSQL 18 is installed with an initialized data directory, but **not running and not a Windows service**. Last log entry 2026-11-29.
  - Docker Desktop files are present but the engine is not running. It is not used.
- Rewrote `docs/PHASE_1_PLAN.md` (revision 2). No application code written; nothing installed.

## 2026-12-01: Phase 1 approved; slice 1 started
- Owner approved Phase 1 plan revision 2 with P-11, P-12 (with safeguards) and P-13, plus manual PostgreSQL startup. Recorded as `DECISIONS.md` #29–34.
- Slice 1, setup step 1 files created:
  - `scripts/start-postgres.ps1` (pg_ctl start/stop/status; no service, no admin)
  - `scripts/db/create-local-databases.sql` + `scripts/db/README.md` (role `aiplatform_app`, databases `aiplatform` and `aiplatform_test`, password via hidden prompt)
  - `.env.example` at the root
  - `.gitignore` (verified: `.env` ignored, `.env.example` not)
  - `.gitattributes`
- `git init -b main` (local only; no commits yet).
- Waiting on owner: start PostgreSQL, run the database script, create `.env`.

## 2026-12-01: Slice 1 progress (owner approved Maven downloads and local commits)
- PostgreSQL started by Claude via `scripts/start-postgres.ps1 start` (pg_ctl; no service). It is listening on port 5432.
  - Note: `listen_addresses` exposes the server on all interfaces (0.0.0.0). This is the owner's own config and was not changed. Flagged to the owner.
- Generated a Spring Boot **4.1.3** Maven skeleton with start.spring.io (Java 21, `com.aiplatform`), inspected it in a scratch folder, and copied in only the wrapper and `pom.xml`. Maven Wrapper 3.3.4 → Maven 3.10.2.
- Pinned versions:
  - springdoc **3.1.1** (its 3.1 line is built on Boot 4.1.0)
  - WireMock **3.13.2** (latest stable; 4.x is beta)
- Build note: Flyway's parent POM (12.4.0) declares a private Redgate feed, which returns 401. Maven falls back to Maven Central. Harmless.
- Code:
  - `PlatformApplication`
  - `config/AdminProperties`: startup fails without a ≥12-character admin password; password redacted in `toString`
  - `config/SecurityConfig`: admin = HTTP Basic, GET reads open, deny by default, stateless; server bound to 127.0.0.1
  - `application.yml`: imports `.env`; Flyway clean disabled
  - Test support: `TestDatabaseSafetyGuard` (P-13), `TestDatabaseConfiguration` (guard → clean → migrate), `@IntegrationTest`, `application-test.yml`
- Tests: `backend\mvnw.cmd -B -ntp test` → **33 run, 0 failures, 0 errors** (TestDatabaseSafetyGuardTest 23, SecurityConfigTest 6, AdminPropertiesTest 3, WireMockSmokeTest 1).
- Not yet run: `PlatformApplicationIT` (needs the owner's database setup and `.env`).
- Commit `e348a2e`: planning docs + setup scripts. The backend will be committed when slice 1 is complete.

## 2026-12-01: Slice 1 complete
- Owner created role `aiplatform_app` and databases `aiplatform` / `aiplatform_test`, and filled `.env`.
- Checks run by Claude (secrets never printed; only `<set>`/`<empty>` and match counts shown):
  - All `.env` keys set; admin password ≥ 12 characters.
  - `psql` as `aiplatform_app` connects to both databases. The role is not a superuser. Server: PostgreSQL 18.6.
  - `backend\mvnw.cmd -B -ntp verify`:
    - unit **33/33 passed**
    - integration `PlatformApplicationIT` **3/3 passed**: guard → clean → migrate on `aiplatform_test`; `current_database() = aiplatform_test`; health UP; `/v3/api-docs` 200
    - **BUILD SUCCESS**
  - Started the packaged app (`java -jar target\platform-backend-0.0.1-SNAPSHOT.jar`) against `aiplatform`:
    - started in 7.9 s; listening on **127.0.0.1:8080 only**
    - `/actuator/health` → `{"status":"UP"}`; Swagger UI 200; `/v3/api-docs` 200
    - admin without login → 401; admin with the `.env` login → 404 (accepted; no admin endpoints yet); unknown path → 401
    - Flyway created `flyway_schema_history` in `aiplatform` (0 migrations so far, as expected)
  - Leak scan: `DB_PASSWORD` and `ADMIN_PASSWORD` found **0 times** in the app log and 14 surefire/failsafe report files.
  - App stopped afterwards.
- README: added "Run the backend locally" (native, no Docker).
- Known, harmless notices:
  - Mockito "self-attaching" warning (affects future JDKs; can add Mockito as a Java agent later)
  - Flyway parent POM Redgate feed 401
  - springdoc "enabled by default" info (intended for local use)
- Owner-side observation, not changed: PostgreSQL `listen_addresses` exposes port 5432 on all interfaces.

## 2026-12-01: Slice 2 complete (database schema). ⏸ Review stop
- Migrations in `backend/src/main/resources/db/migration/`, every line commented:
  - `V1__sources_and_sync_runs.sql`: `sources`, `sync_runs` (status, progress, counts; one active run per source+job via a partial unique index), `sync_run_items` (problems only), `set_updated_at()` trigger function
  - `V2__organizations_and_providers.sql`: `organizations`, `providers`
  - `V3__models_variants_lineage.sql`: `models` (own lowercase slug, `merged_into_model_id`, openness), `model_variants` (`variant_key`, license + origin, parameter count + origin, gated mode), `model_lineage` (no self-links; quantization is a variant, not lineage), `model_modalities` (controlled vocabulary + `derived_from`)
  - `V4__external_ids_and_source_records.sql`: `external_ids` (exactly one target; unique per source+type+normalized id; match_method audit), `source_records` (SHA-256 hash; **DB-level P-3 checks: no `benchmarks` key, no `"artificial_analysis"` anywhere**)
  - `V5__field_claims_and_identity.sql`: `field_claims` (JSON value, never JSON null; one current claim per subject+field+source+path; history via `superseded_at`), view `field_conflicts_v`, `identity_match_candidates` (ordered unique pair; rejected pairs remembered), `model_merge_log`
  - `V6__endpoints_and_prices.sql`: `endpoints` (unique per access source + external model id + tag; `offering_variant`; raw provider name), `endpoint_prices` (unbounded NUMERIC = exact; raw string; `is_variable` for "-1"; tiers; one current price per endpoint+component+tier; history via `valid_to`)
  - `V7__seed_sources.sql`: OpenRouter and Hugging Face (`review_required`, sync enabled); Artificial Analysis (`link_only`, sync disabled, and a CHECK makes enabling impossible)
- Tests: `backend\mvnw.cmd -B -ntp verify`:
  - unit **33/33 passed**
  - integration **28/28 passed**: `SchemaMigrationIT` 3, `SchemaConstraintsIT` 22, `PlatformApplicationIT` 3
  - **BUILD SUCCESS**
- Dev database: the packaged app applied V1–V7 to `aiplatform` ("Successfully applied 7 migrations"). Verified 16 tables and 3 seeded sources with `psql`. App stopped afterwards.
- Session note: the machine/session restarted mid-slice. PostgreSQL was restarted manually with `scripts/start-postgres.ps1 start` (approved method).
- Review guide for the owner: `docs/SCHEMA_WALKTHROUGH.md`.

## 2026-12-01: GitHub remote prepared (no push)
- Owner supplied a private repository. Added `origin` = `https://github.com/DaraTheGod/ai-intelligence-platform.git`. GitHub was not contacted. No upstream tracking. **Nothing pushed**: the first push needs explicit owner approval.
- Pre-push verification:
  - branch `main`; 3 commits (`e348a2e`, `195682c`, `76af1f4`); clean working tree
  - `.env` never committed on any branch
  - all 63 file versions in history scanned: the owner's `DB_PASSWORD` and `ADMIN_PASSWORD` were found 0 times; 0 matches for OpenRouter/OpenAI/HF/AWS/GitHub token patterns or private keys
  - the only non-empty `*PASSWORD=` line is the original placeholder `templates/.env.example: DATABASE_PASSWORD=replace_me`
  - test-only credential `test-admin-password-not-a-secret` is intentional and not a secret
  - commit email is a GitHub no-reply address; commits carry `Co-Authored-By: Claude` trailers

## 2026-12-01: Owner approvals; first push blocked by tool permission
- Schema approved; base/instruct = separate models + lineage (DECISIONS #35–39).
- Pre-push checks passed:
  - clean tree; `main` → `origin`
  - 58 tracked files, with only the two `.env.example` placeholder templates
  - the `Co-Authored-By:` trailer parses as a valid Git trailer
- `git push -u origin main` was **denied by the Claude Code auto-mode safety classifier**. Not retried or worked around. The owner can run the push personally (see report).

## 2026-12-01: Slice 3 complete (sync engine; no real data fetched)
- `common/http`:
  - `HttpProperties` (timeouts 5 s/30 s, generic User-Agent, 3 retries, 1 s backoff ±20%, max server-requested wait 60 s)
  - `HttpClientConfig` (RestClient factory on the JDK HttpClient)
  - `RateLimitHeaders` (Retry-After seconds/date; OpenRouter `X-RateLimit-Reset` epoch ms/s; Hugging Face `RateLimit: "api";r=..;t=..`)
  - `RetryingHttpExecutor`: retries 429/5xx/timeouts; no retry on other 4xx or malformed JSON; gives up if the server asks to wait longer than 60 s
  - `ExternalCallException`: safe code, status and message only
- `common/json/CanonicalJson`: sorted-key canonical JSON + SHA-256 fingerprint
- `common/time/ClockConfig`: injectable UTC clock
- `sources/`:
  - `PayloadSanitizer`: removes `benchmarks` / `artificial_analysis` at any depth (P-3)
  - `SourceRecordWriter`: the only path to `source_records`; always sanitizes; INSERTED/UPDATED/UNCHANGED by fingerprint
  - `ClaimWriter`: field claims with history; unchanged = no write; a value disappearing closes the claim
  - `SyncJob`, `SyncContext` (live progress and counts, item problems, dry-run report, cancel check)
  - `SyncOrchestrator`: background execution; refuses unknown/disabled sources (Artificial Analysis) and second active runs; final status succeeded / partially_succeeded / failed / cancelled
  - `StaleRunRecovery`: marks runs interrupted by a stopped app as failed at startup
  - `SyncExecutorConfig`: bounded pool of 2 threads, queue of 10
- **Deviation from plan, documented:** the planned `SyncLock` (PostgreSQL advisory lock) was not needed. The partial unique index `ux_sync_runs_one_active` already guarantees one active run per (source, job), and it survives restarts.
- **Bug found by tests and fixed:** the JVM and PostgreSQL clocks can differ by milliseconds, which could make `finished_at` earlier than `started_at` and violate `ck_sync_runs_time_order`. The finish time now uses `GREATEST(now, started_at)`.
- Tests:
  - new unit tests: `PayloadSanitizerTest` 3, `CanonicalJsonTest` 4, `RateLimitHeadersTest` 6, `RetryingHttpExecutorTest` 10 (WireMock: backoff 1/2/4 s, Retry-After, give-up on a 3600 s wait, 404 no retry, real read timeouts, malformed JSON, User-Agent, jitter bounds)
  - new integration tests: `SourceRecordWriterIT` 3, `ClaimWriterIT` 4, `SyncOrchestratorIT` 8
  - `cmd /c "...\mvnw.cmd -B -ntp verify"` → exit code 0, **unit 56/56, integration 43/43, BUILD SUCCESS**. Three consistent runs.
- Test-tooling note: PowerShell can report exit code 255 when Maven writes warnings to stderr, even when the build succeeds. The reliable check is to run through `cmd` with a log file and read the exit code and `BUILD SUCCESS`.

## Current blockers (as of 2026-12-01, end of slice 1)
- None for slice 2.
- Not blocking: the Artificial Analysis Data Platform Terms PDF could not be machine-read (a manual read is only needed before any reuse decision).
- Before any public release: review OpenRouter's data-reuse terms (DECISIONS #33).

## Next action
Slice 4: OpenRouter providers + models jobs (fixtures only in tests; no real calls until the slice 5 review stop).
