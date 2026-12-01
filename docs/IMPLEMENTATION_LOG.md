# Implementation Log

Claude Code should update this file after every approved implementation task.

## Status
- Phase: 1, Data Foundation (plan revision 2 approved 2026-12-01)
- Implementation: **Phase 1 complete** (slices 1–11, P-14, G1–G4, creator discovery, Hugging Face import). Dev database: 1,234 models (601 OpenRouter + 633 Hugging Face-only), 828 Hugging Face repos, 1,536 endpoints, 7,528 prices. Waiting: owner approval to push to GitHub; Phase 2 plan.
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

## 2026-12-01: First push done by owner
- The owner ran `git push -u origin main`; remote `main` = `6f4a2d1`.

## 2026-12-01: Slice 4 complete (OpenRouter providers + models jobs; fake server only, no real calls)
- Real-data analysis of the anonymous samples (scratch folder, not in the repo):
  - 734 models: 28 aliases (`~…`; `alias_target` is an object `{name, slug}`; 25/28 targets listed)
  - 20 `:free` and 99 `:batch` offerings; 14 offerings whose plain id is not listed
  - 9 ids with "-1" (variable) prices; modality words also include `speech`, `transcription`, `rerank`, `decisions`
  - one model has `hugging_face_id: ""`
  - 124 providers
- New code:
  - `catalogue/CatalogueWriteRepository`: source-independent, idempotent upserts for organizations, providers, models, variants and external ids, plus modality replace and not-seen marking. Updates only on `IS DISTINCT FROM`; null input never erases another source's value; an existing external id is never silently re-pointed (a conflict becomes a run warning, P-12).
  - `integrations/openrouter/`:
    - `OpenRouterProperties`, `OpenRouterClient` (anonymous GET; follows `links.next`; page limit; loop guard)
    - `OpenRouterModelId` (author/slug, `:offering`, `~alias`)
    - `OpenRouterNormalizer` (pure rules: router = author `openrouter` or a "-1" price; exact " (free)/(batch)" suffix removal; unknown modality → `other` + raw word; empty string = not stated; model claim field map; normalization version 1)
    - `OpenRouterProvidersJob`, `OpenRouterModelsJob` (fixed order: models → offerings → aliases; one transaction per item; one representative offering creates an unlisted base model; unlisted alias target → skipped `ALIAS_TARGET_NOT_LISTED`, no model invented; dry run = read-only preview + report)
  - `SourceRecordWriter.preview()` for dry runs
  - `application.yml`: `app.sources.openrouter.base-url`, `max-pages`
- Design notes:
  - Prices are not taken from `/models`; they come from endpoints in slice 5.
  - `created` is stored as claim `openrouter_listed_at`, not as a release date.
  - Not-seen marking is skipped when any item failed, to avoid false "disappeared" flags.
  - **Modality key limitation:** two unknown words in the same direction would collide on the `model_modalities` primary key. This does not occur in today's data (checked). If it ever happens, it becomes a run warning; the word is still kept in the `architecture` claim and the raw record. A V8 key change will be proposed to the owner if needed. **No schema change was made.**
- Fixtures: `backend/src/test/resources/fixtures/openrouter/models_small.json` (11 representative real models; descriptions shortened; real `benchmarks` removed; one obviously FAKE `artificial_analysis` value added only to test removal) and `providers_small.json` (5 providers).
- Tests:
  - new unit tests: `OpenRouterModelIdTest` 11, `OpenRouterNormalizerTest` 6
  - new integration test `OpenRouterCatalogueSyncIT` 10: idempotency (0 new rows, 10 unchanged on the 2nd run), offerings/aliases/routers, modalities, no Artificial Analysis data stored, empty HF id = unknown, change → updated + claim history, disappeared → not_seen, dry run writes nothing, upstream 503 → failed with a safe summary, `links.next` pagination
  - `cmd /c "...\mvnw.cmd -B -ntp verify"` → exit code 0, **unit 73/73, integration 53/53, BUILD SUCCESS**

## 2026-12-01: Slice 5 complete (OpenRouter endpoints + exact prices; fake server only). ⏸ Review stop next
- Real-data findings that shaped the design (anonymous samples; see SOURCE_REVIEW_LOG):
  - `links.details` is shared by plain and offering ids → fetch each address once; aliases skipped
  - 86 models have tiered `overrides`
  - endpoints carry live uptime/latency/throughput figures
- New code:
  - `integrations/openrouter/PriceParser`:
    - exact `BigDecimal` plus raw text; `"-1"` → variable with no amount; `overrides` → tier rows
    - units only where documented (prompt/completion per_token, request per_request), otherwise `unknown`
    - unknown component → `other` plus raw key
    - unreadable or negative values are reported, never stored as 0
  - `catalogue/PriceRepository.syncPrices`: one current price per (endpoint, component, tier); a change closes the old row and opens a new one (history); a component no longer offered is closed; identical data writes nothing
  - `CatalogueWriteRepository`: `upsertEndpoint`, `findEndpointId`, `findEndpointModel`, `markUnseenEndpoints`
  - `OpenRouterClient.getEndpoints(links.details)`: the path is used as given and validated (must start with `/api/v1/`, no `..`)
  - `OpenRouterEndpointsJob`:
    - candidates are distinct `links.details` of stored, listed, non-alias models
    - fetched only if never fetched, older than `endpoints-stale-after` (24 h), or forced
    - requests spaced by `endpoints-request-interval` (1 s)
    - per-address transaction: raw record without live figures, endpoints, prices, not-seen marking
    - an endpoint is linked to **the model its own `model_id` names** (order-independent); it falls back to the list's model
    - an endpoint is processed **once per run** even if several lists contain it (prevents price flip-flop)
    - an existing endpoint is **never silently moved** to another model (`ENDPOINT_MODEL_CONFLICT` warning)
    - unknown provider name → kept without a provider link plus a `PROVIDER_NOT_MATCHED` warning (never guessed)
    - 404 → skipped; 5xx → failed item (run partially_succeeded)
    - dry run makes **no** endpoint requests and reports addresses, would-fetch count and estimated seconds
  - `sources/SyncCommandLineRunner`: runs `--app.sync.cli-jobs=source:job,...` in order with live progress and the first 25 problems, then exits (0 = ok, 1 = failed/refused); only active when the property is given
- **Additions not in the original slice plan (needed for the review run):** the command-line runner, because the admin API comes in slice 10. **Fix found by a smoke test:** `SecurityConfig` is now only loaded for servlet web apps, so command-line runs without a web server start correctly.
- Not yet verified with real data (to check at the review run):
  - whether free/batch offerings appear as separate endpoint entries (`offering_variant` stays null unless stated)
  - provider-name matching rate
  - meaning of `status` codes (stored raw)
- Fixtures: `endpoints_lfm.json` (real response shape; tier, `discount`, `-1`, a garbage value, an unknown provider, live figures present) and `endpoints_generic.json`.
- Tests:
  - new unit tests: `PriceParserTest` 8, `SyncCommandLineRunnerTest` 2
  - new integration test `OpenRouterEndpointsSyncIT` 9: one fetch per address, aliases not fetched, exact prices/units/tiers/variable, unknown provider not guessed, no live figures stored, fresh lists not refetched, forced identical refetch changes nothing, price history, disappeared endpoint → not_seen, dry run makes no requests, endpoint linked to the model it names, never moved across runs, 404 skipped vs 500 partial
  - `cmd /c "...\mvnw.cmd -B -ntp verify"` → exit code 0, **unit 83/83, integration 62/62, BUILD SUCCESS**
  - CLI smoke test (no network): `--app.sync.cli-jobs=artificial_analysis:models` → `REFUSED: Syncing is not enabled for source 'artificial_analysis'`, exit code 1, as designed

## 2026-12-01: ⏸ Slice 5 review stop: FIRST REAL OPENROUTER SYNC (owner said "go")
- Full report: `docs/reports/2026-12-01_openrouter_first_sync.md`.
- Dry run (2 anonymous GETs, nothing written): 124 providers; 734 entries (587 models, 119 offerings, 28 aliases); 9 routers.
- Real run: providers 124 new; models 733 new + 1 skipped alias (target not listed); endpoints 601/601 addresses fetched in 11:04 with **0 failures**.
- Stored: 601 models, 124 providers, 1,536 endpoints (100% provider-matched), 7,528 exact price rows.
- **All 10 integrity checks = 0.** No Artificial Analysis data, no live figures, no duplicate current prices, amounts equal the raw text.
- Rerun: 0 new rows; 1 real upstream change captured with history (`z-ai/glm-5` added `logprobs`); 0 endpoint requests (fresh).
- No paid calls possible: no OpenRouter key in `.env` or code; GET-only clients.
- **Finding:** 31 time-of-day price tiers (`utc_start`/`utc_end`/`utc_days`) are not stored as rows (no schema column), but are kept in the raw records. Proposal P-14 (V8) awaits owner approval.

## 2026-12-01: Slice 6 complete (Hugging Face client + dry run; NO import possible yet)
- `integrations/huggingface/`:
  - `HuggingFaceProperties`: approved allow-list of 28 organizations and pipeline tags `text-generation`, `image-text-to-text` (P-11); optional `HF_TOKEN` (header only, redacted in `toString`)
  - `HuggingFaceClient`:
    - list by author + pipeline tag with only the verified `expand[]` fields
    - cursor pagination via the `Link` header, **only followed if it stays on the configured host and `/api/models` path**
    - pauses when the `RateLimit` remaining count is low (bounded)
    - repo-id validation before `getModel`
  - `HuggingFaceNormalizer`:
    - license with origin (`cardData` → `license:` tag), custom license name/link
    - `safetensors.total` parameters; gated mode → openness (observed, not inferred from the license)
    - languages (string or list); `base_model` relations from tags and cardData
    - derivative exclusion (quantized/adapter/gguf); documented pipeline-tag → modality mapping
  - `HuggingFaceModelsJob`: **dry run only**, reporting per-organization listed / would_import / excluded / licenses and flagging organizations with no matching repos. A real run is refused with `NOT_ALLOWED_YET` until slice 7 (identity rules) and the owner's approval of real dry-run counts (DECISIONS #29).
- `SyncExceptions.SyncPreconditionException`: deliberate refusals are reported as a clear failure, not an "unexpected error" with a stack trace.
- `HttpClientConfig.externalRestClientFactory` made public (used by tests across packages).
- Fixtures (`fixtures/huggingface/`, from real anonymous samples; `downloads` removed): `list_qwen_text_generation.json` (3 real repos + 1 GGUF derivative), `model_inclusionai.json`.
- Tests:
  - new unit tests: `HuggingFaceNormalizerTest` 9, `HuggingFaceClientTest` 7
  - new integration test `HuggingFaceDryRunIT` 2
  - `cmd /c "...\mvnw.cmd -B -ntp verify"` → exit code 0, **unit 99/99, integration 64/64, BUILD SUCCESS**
- No real Hugging Face request was made in this slice.

## 2026-12-01: P-14 implemented (time-of-day price tiers, migration V8)
- Owner approved P-14 and asked for an Artificial Analysis-inspired gap analysis and a revised six-phase roadmap before Phase 1 ends (DECISIONS #40-42).
- `V8__price_tier_conditions.sql`:
  - new column `endpoint_prices.tier_conditions` (JSONB object, non-empty, or NULL)
  - the one-current-price index now also includes `COALESCE(tier_conditions, '{}')`
- `PriceParser`: tier keys are classified from the data alone:
  - known components → prices
  - `min_prompt_tokens` → size tier
  - `utc_*` → time conditions (kept exactly, **not interpreted**)
  - any other text value → price (`other`); any other non-text value → condition plus a note
  - a tier with no condition is ignored with a note
- `PriceRepository`: the current-price key includes canonical conditions; the condition is stored as JSONB.
- Tests:
  - new unit tests in `PriceParserTest` (+3): real time-tier shape, size + time combined, unknown key kept as condition
  - `SchemaConstraintsIT` (+1): conditions are part of the one-current-price rule (key order irrelevant); `{}` and arrays rejected; exact values preserved
  - `OpenRouterEndpointsSyncIT`: fixture has 2 real-shaped time tiers stored with exact conditions
  - `SchemaMigrationIT` now expects V1-V8
  - `mvnw verify` → exit code 0, **unit 102/102, integration 65/65, BUILD SUCCESS**
- Dev database: V8 is applied on the next app start. The 31 real time tiers are stored on the next endpoints refresh (after 24 h or a forced run). No extra real calls were made for this.

## 2026-12-01: Slice 7 complete (identity resolution + Hugging Face write path; fake servers only)
- `identity/IdentityResolver` implements the owner-approved P-12 rules (DECISIONS #30), in order:
  1. already linked by the source's own id
  2. **explicit reference**: OpenRouter `hugging_face_id` ↔ Hugging Face repo, in both sync orders
  3. **exact slug only without conflict**: a conflict means the model already carries a different HF repo, or OpenRouter names another repo. A conflict gives a separate model (slug suffix `~or`/`~hf`) plus a review candidate.
  4. otherwise a new model
  - When OpenRouter attaches to a model created from Hugging Face, OpenRouter's slug is applied if free, so slugs don't depend on order.
- `identity/CandidateService`: idempotent suggestions (ordered pair, never re-suggested once decided). Rule 4 detection: same creator organization, OpenRouter-only vs Hugging Face-only model, names equal after normalizing or differing only by a version label (`v0.3`, `2507`). **Suggestions only.**
- `identity/ModelMergeService`: **owner-confirmed** merge in one transaction.
  - The survivor is the OpenRouter-known model, otherwise the older one.
  - Variants, endpoints, identifiers, claims (colliding current claims closed first), modalities, lineage (no self/duplicate links) and other pending candidates are moved.
  - The merged row keeps `merged_into_model_id` as a redirect; the merge is logged with counts.
  - `reject` records the decision.
- `identity/IdentityProperties`: `app.identity.organization-aliases` (rule 5: only owner-approved mappings, e.g. a Hugging Face author to an OpenRouter organization). **Empty until approved.**
- `HuggingFaceModelsJob` real import:
  - per-repo transaction: raw record, organization, identity resolution, model (repo name never overrides OpenRouter's name), openness from gated status, `weights_original` variant with license/params/gated/sha/pipeline/library/languages/tags/dates, `hf_repo_id` identifier with its match method, variant claims with JSON paths, modalities from the pipeline mapping
  - then lineage (finetune/merge; quantized/adapter excluded), similar-name candidates, and not-seen marking per allow-listed organization
  - **Runs only with `app.sources.huggingface.import-approved=true`** (default false); otherwise `NOT_ALLOWED_YET`
- `OpenRouterModelsJob` now uses the resolver, records the match method on `openrouter_model_id`, warns on identity conflicts, resolves offerings and aliases through identifiers, and runs candidate detection.
- `CatalogueWriteRepository`: `createModel`, `updateModel` (name authority flag), `renameModelIfFree`, `setOpenness`, `upsertHfVariant`, `hfReposOfModel`, `ensureLineage`.
- Tests:
  - new unit test `CandidateServiceTest` 4 (base vs instruct are NOT suggested)
  - new integration test `IdentityResolutionIT` 5, with fake OpenRouter + Hugging Face:
    - expected identities for every rule
    - **same grouping, candidates and slugs whichever source runs first**
    - rerunning both sources changes nothing
    - owner merge moves everything and keeps a redirect; a later HF sync makes no duplicate; a second confirm is refused
    - a rejected suggestion is never raised again
  - `cmd /c "...\mvnw.cmd -B -ntp verify"` → exit code 0, **unit 106/106, integration 70/70, BUILD SUCCESS**
- No real Hugging Face request was made; no real import is possible without the owner's flag.

## 2026-12-01: Slice 8 + ⏸ REAL Hugging Face dry run (nothing imported)
- Code:
  - `HuggingFaceRepoImporter`: shared store + read-only identity preview
  - models dry run now includes an identity preview per organization
  - `HuggingFaceLinkedReposJob`: repos named by OpenRouter outside the allow-list; 404/401/403 skipped; derivatives excluded; 24 h freshness; creator name pairs; real run behind `import-approved`
- **Real dry run** (anonymous, free; V8 applied to the dev database at app start):
  - models: 56/56 list requests; 2,888 listed, 604 derivatives excluded, **2,284 would import** (97 join OpenRouter models by explicit reference, **2,185 new Hugging Face-only models**, 2 conflicts for review)
  - linked-repos: 200 named by OpenRouter (134 covered by the allow-list job); 66 fetched; 5 excluded; 2 not accessible (401)
  - **Nothing written:** Hugging Face records, variants and identifiers = 0
- **Bug found by the real dry run and fixed** (commit `e8fb533`): 2 repos renamed on Hugging Face (`CohereForAI/...` → `CohereLabs/...`, `cognitivecomputations/...` → `dphn/...`) were previewed as new models, which would have duplicated them. Both names now resolve to one repo through OpenRouter's explicit reference (`REPO_RENAMED` note). Re-run: **59/59 = explicit_reference**.
- Tests: `HuggingFaceLinkedReposIT` 2 (incl. the rename case); `mvnw verify` → **unit 106/106, integration 72/72, BUILD SUCCESS**.
- Owner decisions open: D-1 (14 creator name pairs), D-2 (import scope: all / popularity floor / linked only), D-3 (approve the import). Report: `docs/reports/2026-12-01_huggingface_dry_run.md`.
- Planning deliverables for DECISIONS #42 (owner review, no implementation): `docs/AA_GAP_ANALYSIS.md` (based on Artificial Analysis's public pages read as a human reference, ~1 Dec 2026), `docs/ROADMAP_REVISED.md`.

## 2026-12-01: Owner round 6 (D-1..D-4) + slices 9-11 + Phase 1 review
- Decisions recorded (DECISIONS #43-47). `ROADMAP_REVISED.md` approved as the working roadmap; `ROADMAP.md` marked superseded.
- **D-1 aliases:** checked 14 Hugging Face organization profiles (official API) against OpenRouter's own creator names and explicit links. Rule: HF-verified org + matching official name + explicit links. **Mapped only deepseek-ai→deepseek and perplexity-ai→perplexity**; all others stay unmapped (`IdentityPropertiesBindingIT`).
- **D-2 threshold dry run** (real, anonymous; nothing written):
  - ≥1k: 1,157 eligible / 1,061 new
  - ≥5k: 617 / 521
  - ≥10k: 490 / 401 (vs 2,284 / 2,185 with no threshold)
  - Southeast Asian creators drop to 0 at ≥5k/10k.
  - The five availability categories are reported separately.
  - `downloads` (last 30 days) used for the report only and stripped before any storage.
  - Report: `docs/reports/2026-12-01_hf_thresholds_and_aliases.md`.
- **Slice 9 (read API):** models (filters, sort, paging, routers excluded by default), detail with identifiers and attribution, variants, lineage, endpoints with exact prices as text, provenance + conflicts, organizations, providers, endpoints, price history, sources; 308 redirect for merged models.
- **Slice 10 (admin API):** sources, jobs, start (202) / list / detail / items / cancel runs, identity candidates confirm/reject. Error envelope `{code,message,requestId}` with `X-Request-Id`.
- **Slice 11 (docs):** API_DESIGN rewritten to match the implementation; DATA_DICTIONARY added; ARCHITECTURE/DATABASE_DESIGN notes; README API usage; `docs/reports/PHASE_1_REVIEW.md`.
- Test fix: `SecurityConfigTest` now scoped to an empty controller (it tests access rules only).
- Tests: `cmd /c "...\mvnw.cmd -B -ntp verify"` → exit code 0, **unit 106/106, integration 88/88, BUILD SUCCESS**.
- Real-app smoke test on the dev database: 592 models (routers excluded), 40 embedding models, sources listed, 400 on bad size, admin 401 without login and OK with login. App stopped.
- PostgreSQL was restarted manually (crash recovery completed normally).
- Not done by instruction: Hugging Face import, Phase 2, paid calls, GitHub push.

## 2026-12-01: Round 7: final Hugging Face import selection report (read-only; nothing imported)
- Decisions recorded (DECISIONS #48-53): D-2 scope = ≥5,000 downloads (30 days) + exceptions (OpenRouter-linked; aisingapore/SeaLLMs), additive; D-3 not authorized; 12 aliases stay unmapped; Option A identity rule; push only after Phase 1 closes.
- Read-only preview: SELECT-only export (read-only session) + anonymous Hugging Face GETs (56 list + 101 repo, run twice) + a standalone script mirroring the Java rules. It reproduces the app's dry-run figures (2,888 / 604 / 617 / 97 / 59).
- Result:
  - **761 selected**: 575 new Hugging Face-only models, 185 joining OpenRouter models (explicit), 1 conflict for review (Voxtral named by two OpenRouter models)
  - 4 inaccessible (401); 612 derivatives excluded
- Reconciliations:
  - 94 vs 93 = `baidu/ernie-5.5-flash-preview` has an empty OpenRouter endpoint list
  - 97 vs 59 = full table of all 200 named repos
- **Gaps found (presented for approval, not changed):**
  - G1: no threshold/exception filter
  - G2: linked-repos job skips allow-list-author repos outside the listing (28)
  - G3: renamed repos in the listing (2 false Llama conflicts + 1 Cohere duplicate)
  - G4: OpenRouter-linked derivatives excluded (decision)
- Files: `docs/reports/2026-12-01_hf_import_selection_report.md`, `..._hf_import_preview.csv` (761 rows), `..._not_selected_or_excluded.csv`.
- No database writes, no code/schema changes, no import, no push, no paid calls.

## 2026-12-01: Finishing Phase 1: G1–G4, creator discovery, Hugging Face import (owner said "go")
- Decisions by Claude under #55, recorded as DECISIONS #56–59 (owner direction #54–55 recorded first).
- **Code:**
  - `HuggingFaceModelsJob` rewritten into one rule-based flow:
    1. list the seed creators
    2. fetch every OpenRouter-named repo the listings missed (G2), following renames as "also known as" (G3)
    3. discover the creators of OpenRouter-linked repos (#56)
    4. select: ≥5,000 downloads OR OpenRouter-linked OR aisingapore/SeaLLMs OR already imported (G1)
  - OpenRouter-linked derivatives are included (G4), stored as `weights_quantized` when quantized/GGUF.
  - `HuggingFaceLinkedReposJob` removed (merged in), along with the threshold comparison report.
  - Settings: `min-downloads`, `always-include-organizations`, `discover-linked-creators`.
  - `getModel` now requests the same `expand[]` fields as the list (verified by anonymous GET, including through a rename redirect).
  - `IdentityResolver`: conflict models get the `~hf` marker (#59). Migration **V9** renames the model created by the old rule (data only).
- **Tests:**
  - new `HuggingFaceSelectionIT`: selection, discovery, renames, 404/401, G4, a stays-tracked check, idempotency, conflict marker
  - `HuggingFaceDryRunIT` updated; `HuggingFaceLinkedReposIT` removed (its cases moved into the new test)
  - `cmd /c "...\mvnw.cmd -B -ntp verify"` → **unit 106/106, integration 90/90, BUILD SUCCESS**
- **Real dry run:** 828 selected; the approved 761-row preview reproduced exactly (761/761 rows, same identity outcome), plus 10 G4 and 57 discovered repos.
- **Import:** 828 new, 0 failed, 4 skipped (401). Two reruns: 0 new, 0 changed. All integrity checks 0.
- Report: `docs/reports/2026-12-01_hf_import.md`.
- Free anonymous Hugging Face GETs only; no paid calls; nothing pushed.

## 2026-12-01: Owner decisions after the import
- Voxtral identity conflict merged (DECISIONS #60):
  - confirmed through `POST /api/v1/admin/identity-candidates/{id}/confirm`
  - the `-stt` follow-up suggestion rejected (kept separate)
  - follow-up HF syncs: 1 change, then 0
- Active models: 1,233 (1,234 rows; 1 merged and redirecting).
- UI direction recorded (#61): clean, explore-style, easy to use; mock-ups first in the Phase 2 plan.
- GitHub push approved by the owner (#52).

## Current blockers (as of 2026-12-01, end of slice 1)
- None for slice 2.
- Not blocking: the Artificial Analysis Data Platform Terms PDF could not be machine-read (a manual read is only needed before any reuse decision).
- Before any public release: review OpenRouter's data-reuse terms (DECISIONS #33).

## Next action
- Claude: write the Phase 2 plan (scheduled syncs, dashboards, freshness/growth views) for approval. No Phase 2 code before approval.
