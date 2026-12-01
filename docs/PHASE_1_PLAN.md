# Phase 1 Plan: Data Foundation (revision 2)

**Status:** **Approved 2026-12-01** by the product owner, subject to `DECISIONS.md` items 29–34.
**Revised:** 2026-12-01, after the owner's round-2 decisions (`docs/DECISIONS.md` items 18–28).
**Budget:** $0. Only free GET requests to OpenRouter and Hugging Face; no paid calls, no installs beyond what is listed and approved.

---

## 0. Goal and scope

**Goal:** a local backend, with no Docker, that builds a **source-independent model catalogue** from two sources:

- **OpenRouter:** API-accessible models, providers, endpoints, prices, modalities.
- **Hugging Face:** open-weight models (including ones *not* on OpenRouter), model-card metadata, licenses, lineage.

The same model never appears twice, and every value can be traced to its source and retrieval time. The catalogue is readable through a documented REST API.

**In scope:**
- PostgreSQL schema
- the sync engine
- the OpenRouter and Hugging Face adapters
- identity matching
- read and admin APIs
- tests and docs

**Out of scope:**
- the frontend
- user accounts
- inference/playground
- the Python service
- benchmarks
- scheduled syncs
- any third source
- Artificial Analysis data (any form)

### What changed from revision 1

| Area | Revision 1 | Revision 2 |
|---|---|---|
| Hugging Face role | Enrichment of 179 OpenRouter-linked models | **A full model source**: open-weight models from approved creators, plus linked models |
| Catalogue structure | model → endpoint | **organization → model → variant → endpoint**, with lineage, claims and identity review |
| Local environment | Docker Compose PostgreSQL | **Your native PostgreSQL 18**. No Docker anywhere. |
| Integration tests | Testcontainers | **Dedicated local test database** with a safety guard |
| Phase 1 size | Medium (9 slices) | **Large (11 slices)**, mainly because of identity matching |

---

## 1. Verified facts this plan relies on (checked 2026-12-01)

| Fact | How verified |
|---|---|
| **Spring Boot 4.1** requires Java 17+ and is compatible up to Java 26, so **JDK 21 is supported**. | Official system requirements in the Spring Boot v4.1.0 source docs ([link](https://github.com/spring-projects/spring-boot/blob/v4.1.0/documentation/spring-boot-docs/src/docs/antora/modules/ROOT/pages/system-requirements.adoc)); current docs page for 4.2 ([link](https://docs.spring.io/spring-boot/system-requirements.html)) |
| Latest 4.1 patch is **4.1.3** (2026-11-20); 4.2.0 came out 2026-11-19. | [spring.io blog](https://spring.io/blog/2026/11/20/spring-boot-4-1-3-available-now/) |
| OpenRouter `/models?output_modalities=all` returns **734 models in one response** (`total_count`, `links.next`); `/providers` returns 124. | Anonymous GET, 2026-12-01 |
| OpenRouter models carry a `benchmarks` object with **`artificial_analysis`** scores. | Anonymous GET |
| Hugging Face `GET /api/models` supports `author`, `pipeline_tag`, `sort`, `direction`, `limit`, and **`expand[]`** (we used `cardData`, `safetensors`, `tags`, `pipeline_tag`, `gated`, `createdAt`, `lastModified`, `sha`, `downloads`). | Anonymous GET |
| Hugging Face pagination is a **cursor in the `Link: <…>; rel="next"` header**. | Response headers |
| Hugging Face rate-limit headers: `RateLimit-Policy: "fixed window";"api";q=500;w=300` (500 per 300 s anonymous) and `RateLimit: "api";r=499;t=226` (remaining, seconds to reset). | Response headers |
| Hugging Face lineage is machine-readable, e.g. `Qwen/Qwen3-14B` has tag `base_model:finetune:Qwen/Qwen3-14B-Base`, and the GGUF repo `unsloth/Qwen3.8-27B-GGUF` has `base_model:quantized:Qwen/Qwen3.8-27B`. | Anonymous GET |
| Hugging Face license is in `cardData.license` (e.g. `apache-2.0`) or tag `license:*`; the top-level `license` can be null. Parameter count is in `safetensors.total`. | Anonymous GET |
| Your PostgreSQL 18 server is installed with an initialized data directory, but **it is not running and is not a Windows service**. It was last running 2026-11-29. | Local read-only check |
| Docker Desktop is installed at `C:\Program Files\Docker` but its engine is not running. **This plan does not use it.** | Local read-only check |

To confirm when slice 1 builds (versions not managed by Spring Boot):
- **springdoc-openapi:** its 3.x line targets Spring Boot 4. The exact version for 4.1 will be pinned after a build check.
- **WireMock:** its compatibility with Spring Boot 4.1 will be confirmed with a smoke test. Fallback: OkHttp MockWebServer, also Docker-free.

Flyway's version is managed by Spring Boot, and Redgate's docs list PostgreSQL 18 as verified.

---

## 2. Technology (approved items marked ✅)

| Item | Choice |
|---|---|
| Java | ✅ Temurin JDK 21 LTS (installed) |
| Spring Boot | ✅ **4.1.x, latest patch (4.1.3 today)**. Verified compatible with Java 21; mature patch line. |
| Build | ✅ Maven + Maven Wrapper (`mvnw.cmd`). No separate Maven install needed. |
| Data access | ✅ Plain SQL with `JdbcClient`. No ORM. |
| Migrations | Flyway (`flyway-core` + `flyway-database-postgresql`) |
| Database | ✅ Your native PostgreSQL 18: database `aiplatform` (dev) and `aiplatform_test` (tests) |
| HTTP client | Spring `RestClient` + our small retry/rate-limit helper |
| API docs | springdoc-openapi 3.x (Swagger UI) |
| Tests | JUnit 5, AssertJ, Mockito, MockMvc (all from `spring-boot-starter-test`), WireMock (fake external APIs, runs inside Java) |
| Config & secrets | `.env` in the project root (git-ignored), loaded by Spring's built-in `spring.config.import=optional:file:../.env[.properties]`. No extra library. |

### Docker check of every tool

| Tool | Needs Docker? | Plan |
|---|---|---|
| Spring Boot, Maven Wrapper, Flyway, PostgreSQL JDBC driver, springdoc | No | Use |
| JUnit, AssertJ, Mockito, MockMvc | No | Use |
| WireMock (as a Java library) | No (a Docker image exists, but we won't use it) | Use |
| **Testcontainers** | **Yes** | **Removed** |
| **`spring-boot-docker-compose` module** | **Yes** | **Not used** |
| **`spring-boot:build-image` (Buildpacks)** | **Yes** | **Not used** |
| Embedded PostgreSQL libraries | No, but they download their own PostgreSQL | Not needed; you already have PostgreSQL |
| Later: Next.js (Node 26), FastAPI in a Python venv, Ollama, lm-eval, Ragas | No | Native |
| Later: **Inspect AI agent sandboxes** | Its sandboxed agent tasks commonly use Docker | **Verify in Phase 4/5**; look for a local sandbox option |
| Later: **vLLM** | Officially Linux-focused; on Windows probably needs WSL2 or Docker | **Verify in Phase 5** before committing to it |

---

## 3. Architecture

```text
            your browser (Swagger UI / curl)            .env (secrets, local only)
                        │                                      │
                        ▼                                      ▼
┌──────────────── Spring Boot backend (localhost:8080) ────────────────────┐
│  api/         read API + admin API  (error envelope, request IDs, auth)  │
│  catalogue/   organizations · models · variants · providers · endpoints  │
│  identity/    matching · lineage · candidates · merges · field precedence│
│  sources/     source registry · sync runs · progress · locks · claims    │
│  integrations/ ── CatalogueSourceAdapter (one interface) ──              │
│        ├── openrouter/   (client, DTOs, normalizer, 3 sync jobs)         │
│        └── huggingface/  (client, DTOs, normalizer, 2 sync jobs)         │
└───────────────┬───────────────────────────────────────┬──────────────────┘
                ▼                                       ▼
   PostgreSQL 18 (native)                  openrouter.ai / huggingface.co
   aiplatform  |  aiplatform_test          (free anonymous GETs only)
```

**How a source plugs in.** Every source is an *adapter* that turns the source's JSON into the same neutral records:
- organization
- model
- variant
- provider
- endpoint
- price
- claim (one sourced fact)

The `identity` module then decides whether a record matches something we already have. **This is what keeps the catalogue source-independent.** OpenRouter and Hugging Face are just the first two adapters.

---

## 4. Catalogue design: the layers

### 4.1 The concepts in plain words

| Concept | Meaning | Example |
|---|---|---|
| **Organization** | A company or group. It can be a creator, a provider, or both. | Google (creates Gemma, also serves models) |
| **Model** | One trained model with its own behavior. **Base and instruct versions are different models**, linked by lineage. | `Qwen3-14B` (instruct) and `Qwen3-14B-Base` |
| **Model variant** | A concrete release or form of the *same* model: original weights, quantized weights, or a dated API snapshot | HF repo `Qwen/Qwen3-14B` (original weights); an OpenRouter listing with its dated `canonical_slug` (format `author/name-YYYYMMDD`); later a GGUF quantized file used by Ollama |
| **Lineage** | How models derive from each other | `Qwen3-14B` *finetune of* `Qwen3-14B-Base` |
| **Provider** | A service that runs models for you | DeepInfra, Together; later your own Ollama |
| **Endpoint** | A model (variant) served by a provider, through an access route, with its own limits and prices | *(illustrative)* a model at provider X with quantization Y, reached via OpenRouter: real values come only from synced data |
| **Claim** | One fact about something, from one source, at one time | "license = apache-2.0, from Hugging Face cardData, retrieved 2026-12-01 10:02" |

A model **does not need endpoints**. Hugging Face-only models have zero endpoints, and that is valid.

### 4.2 Tables (16) and relationships

```text
organizations 1──* models (creator) ── models 1──* model_variants
organizations 0..1──* providers        models *──* models  (model_lineage)
providers 1──* endpoints *──1 models   endpoints *──0..1 model_variants
endpoints 1──* endpoint_prices         models 1──* model_modalities
sources 1──* external_ids ──► exactly one of: organization | provider | model | variant | endpoint
external_ids 1──* source_records 1──* field_claims ──► one subject
sources 1──* sync_runs 1──* sync_run_items
identity_match_candidates (model A, model B) → model_merge_log
```

| # | Table | Purpose | Key rules |
|---|---|---|---|
| 1 | `sources` | Registry: OpenRouter, Hugging Face, Artificial Analysis (`link_only`, never synced) | `source_key` unique; `source_type` (aggregator_api / model_hub / direct_provider_api / local_runtime / reference_only); reuse status; attribution text |
| 2 | `sync_runs` | One row per sync job run | `job_type`; status (queued/running/succeeded/partially_succeeded/failed/cancelled); **progress**: `phase`, `total_items`, `processed_items`; counts: inserted/updated/unchanged/failed/skipped. Only one running run per (source, job_type). |
| 3 | `sync_run_items` | Problems only: failed, skipped and warning items | external id, error code, HTTP status, safe message |
| 4 | `organizations` | Creators and providers as real entities | `slug` unique; `display_name` nullable (unknown stays null) |
| 5 | `providers` | Who serves models | `slug` unique; `organization_id` nullable; `provider_type` (hosted_api / aggregator / local_runtime / self_hosted) |
| 6 | `models` | Canonical model identity | Our own `slug` (unique, stable); `creator_organization_id`; `model_kind` (model/router); `openness_status` (unknown / open_weights / open_weights_gated / api_only_observed); resolved display fields; `merged_into_model_id` (set when merged; never deleted); `listing_status` + `last_seen_at` |
| 7 | `model_variants` | Releases/forms of one model | `variant_type` (api_listing / weights_original / weights_quantized / api_snapshot); `format` (safetensors/gguf/…), `quantization`, `parameter_count` + origin, license value + origin, `gated`, `repo_sha`, `pipeline_tag`, `languages`, `library_name` |
| 8 | `model_lineage` | Model-to-model relations | relation: finetune / quantization-of / adapter / merge; from Hugging Face `base_model:*` tags; unique (child, parent, relation) |
| 9 | `model_modalities` | Input/output modalities | Controlled vocabulary (text/image/audio/video/file/embeddings/other); `derived_from` (openrouter_architecture / hf_pipeline_tag_mapping) |
| 10 | `external_ids` | Every identifier a source uses for one of our entities | `(source_id, id_type, external_id_normalized)` unique; exactly one target foreign key set (enforced by a CHECK). id_types: openrouter_model_id, openrouter_canonical_slug, openrouter_alias, openrouter_author, openrouter_provider_name, hf_repo_id, hf_author. |
| 11 | `source_records` | The sanitized raw payload per external item, with its fingerprint | `payload_hash`; `retrieved_at`; `source_url`; `source_updated_at`; `normalization_version`. **`benchmarks` removed before insert.** Unchanged hash = no rewrite. |
| 12 | `field_claims` | Field-level provenance with history | (subject, `field_key`, value, `source_record_id`, `observed_at`, `superseded_at`). A changed value closes the old claim and adds a new one. **Conflicts** = current claims from different sources disagreeing, shown by a database view. |
| 13 | `identity_match_candidates` | "These two might be the same model" for **you** to decide | status pending/confirmed/rejected; reason + evidence; nothing auto-merges from here |
| 14 | `model_merge_log` | Audit of confirmed merges | survivor, merged id, who/when, what was re-pointed |
| 15 | `endpoints` | Model served by a provider via an access route | `access_source_id` (OpenRouter now; "direct" later); `offering_variant` (`:free`, `:batch`…); `external_tag`; `quantization`; context and output limits; `status_raw`; unique (access_source, external_model_id, external_tag) |
| 16 | `endpoint_prices` | Exact prices with history | component, unit, currency, `amount` NUMERIC (nullable), `raw_value`, `is_variable` (for `"-1"`), `tier_min_prompt_tokens`, `valid_from`/`valid_to` |

### 4.3 Identity matching: how duplicates are avoided (P-12, needs approval)

All matching is deterministic: the same input always gives the same result, **whichever source syncs first**.

| Rule | Evidence | Action |
|---|---|---|
| 1 | OpenRouter model has `hugging_face_id` = a Hugging Face repo (case-insensitive) | **Auto-link.** The Hugging Face repo becomes a `weights_original` variant of the same model. |
| 2 | Same `namespace/name` after lowercasing and removing OpenRouter's `:variant` suffix (e.g. `qwen/qwen3-14b` and `Qwen/Qwen3-14B`) | **Auto-link only if there is no conflicting evidence** (same creator organization, no conflicting current claims on identity-relevant fields); marked `match_method = exact_slug` and reviewable. **With any conflict → review candidate instead.** (Approved with this safeguard, DECISIONS #30.) |
| 3 | Hugging Face tag `base_model:quantized:X`, `adapter:X` or `finetune:X`, and X is in the catalogue | Quantized → **variant of X**. Finetune/adapter → **separate model** with a lineage link to X. |
| 4 | Same creator, similar names, no explicit evidence (e.g. `mistralai/mistral-7b-instruct` vs `mistralai/Mistral-7B-Instruct-v0.3`) | **Candidate only.** It goes to your review list and is never merged automatically. |
| 5 | Organizations: OpenRouter author `qwen` vs Hugging Face author `Qwen` | Auto-link on exact case-insensitive match. Otherwise a mapping you approve in a config file (e.g. `x-ai` ↔ `xai-org`). |

When you confirm a candidate, the two models **merge**:
- the survivor keeps all variants, endpoints and external IDs
- the other row is kept with `merged_into_model_id`, so old links still work
- the merge is logged

### 4.4 Which source wins for each displayed field

All values are kept as claims. This rule only picks what is *shown*.

| Field | Precedence | Note |
|---|---|---|
| Display name | OpenRouter `name` → Hugging Face repo name | |
| Description | OpenRouter `description` → none | **We do not copy Hugging Face README text.** We link to the model card. |
| Context length | OpenRouter (served limit) | Hugging Face config not fetched in Phase 1 |
| License | Hugging Face `cardData.license` → Hugging Face `license:` tag → unknown | OpenRouter supplies no license |
| Parameter count | Hugging Face `safetensors.total` only | Labelled "creator-provided via Hugging Face" |
| Release date | **null** | OpenRouter `created` is its *listing* date and Hugging Face `createdAt` is the *repo* date. Neither is a release date, so both are stored under honest names. |
| Modalities | OpenRouter architecture → Hugging Face `pipeline_tag` via a documented mapping | Records `derived_from` |
| Openness | Public non-gated Hugging Face weights → `open_weights`; gated → `open_weights_gated`; otherwise `unknown` | Observed fact, not inferred from the license |
| Languages | Hugging Face `cardData.language` | Useful later for Khmer (`km`) |

---

## 5. Hugging Face selection policy (P-11, needs approval)

Hugging Face hosts millions of repositories, most of them personal experiments. To keep data **reliable over large** (a project principle), Phase 1 imports:

1. **All Hugging Face repos linked from OpenRouter** (`hugging_face_id`, 179 today).
2. **Repos from an approved list of creator organizations** that also match these:
   - pipeline tags `text-generation` or `image-text-to-text`
   - excluding quantized and adapter repos (those come in the Local AI Lab phase)

Before anything is written, a **dry run** reports how many repos would be imported per organization. You approve the real import after seeing the counts.

**Draft allow-list for you to edit.** Names are as I know them. The dry run flags any that don't exist.

- Major labs: `meta-llama`, `mistralai`, `Qwen`, `google`, `microsoft`, `deepseek-ai`, `nvidia`, `openai`, `ibm-granite`, `allenai`, `CohereLabs`, `tiiuae`, `zai-org`, `moonshotai`, `MiniMaxAI`, `baidu`, `tencent`, `LiquidAI`, `HuggingFaceTB`, `apple`, `inclusionAI`, `xai-org`, `ai21labs`, `stepfun-ai`, `internlm`, `01-ai`
- **Southeast Asian / multilingual (relevant to Khmer):** `SeaLLMs`, `aisingapore`

---

## 6. Synchronization design

### 6.1 Jobs (each started manually; each is a separate run)

| Source | Job | Requests | Avoiding unnecessary requests |
|---|---|---|---|
| OpenRouter | `providers` | 1 | — |
| OpenRouter | `models` | 1 (all 734, all modalities); follows `links.next` if they ever paginate | Unchanged payload hash → no database writes |
| OpenRouter | `endpoints` | ≈734 the first time, then only what's needed | Refetch a model's endpoints only if its `/models` entry changed, it's new, or the last fetch is older than 24 h (configurable). `force=true` refetches all. Throttled to 1 request/second. |
| Hugging Face | `models` | ≈1–3 list calls per organization (up to 1000 repos per page, with `expand[]`) | No per-repo calls for allow-listed organizations, because `expand[]` returns everything needed |
| Hugging Face | `linked-repos` *(merged into `models` on 2026-12-01, DECISIONS #57)* | Only OpenRouter-linked repos not covered by the organization lists | Skips repos fetched in the last 24 h unless forced; reads `RateLimit` headers and slows down before hitting the limit |

The recommended order is OpenRouter `providers` → `models` → `endpoints` → Hugging Face `models` → `linked-repos`. **Any order gives the same final catalogue.** A test proves this.

### 6.2 Background runs, progress and errors

- A `POST` starts a job in a background thread and immediately returns **202 + run ID**.
- `GET /admin/sync-runs/{id}` shows the phase, `processed/total` and counts while the job runs. `GET …/items` lists problems.
- **Cancel** stops after the current item, giving status `cancelled`.
- A second start of the same job → **409**. This is enforced by the database, so it holds even across restarts.
- If the app stops mid-run, the next startup marks that run `failed (interrupted)`.
- One bad item never stops a run. The run ends `partially_succeeded`, with the item listed.

### 6.3 Special cases handled

| Case | Handling |
|---|---|
| Aliases (`~google/gemini-…-latest`, `alias_target`) | Stored as an `openrouter_alias` external id pointing to the target model; no new model |
| Offering variants (`:free`, `:batch`, `:nitro`) | Endpoint attribute `offering_variant`, under the same model |
| Router pseudo-models (`openrouter/auto`) | `model_kind = router`; excluded from model lists by default |
| Price `"-1"` | `amount = NULL`, `is_variable = true`, shown as "varies" |
| Tiered prices (`pricing.overrides`, `min_prompt_tokens`) | Extra price rows with `tier_min_prompt_tokens` |
| Missing price/field | NULL; never 0 or "" |
| `benchmarks` (Artificial Analysis, Design Arena…) | **Removed by `PayloadSanitizer` before hashing and storage.** A test checks every stored payload. |
| Hugging Face license `other` with `license_name`/`license_link` | Both stored; displayed as the named custom license |
| Hugging Face gated repo | Metadata still readable; `gated = true`, openness `open_weights_gated` |
| Hugging Face repo deleted/renamed (404) | Warning item; the variant becomes `not_seen` and is not deleted |

---

## 7. External API integration details

| | OpenRouter | Hugging Face |
|---|---|---|
| Base URL (configurable) | `https://openrouter.ai/api/v1` | `https://huggingface.co/api` |
| Calls | `GET /providers`, `GET /models?output_modalities=all`, `GET /models/{author}/{slug}/endpoints` | `GET /models?author=…&pipeline_tag=…&limit=1000&expand[]=…` (cursor via `Link` header), `GET /models/{repo_id}` |
| Auth (Phase 1) | None (anonymous, approved) | None; optional `HF_TOKEN` in `.env` raises limits if ever needed |
| Rate limits | 429 with `X-RateLimit-*` / `Retry-After` | 500 requests per 5 minutes anonymous; `RateLimit` headers give remaining and reset seconds |
| Timeouts | Connect 5 s, read 30 s | Same |
| Retries | Up to 3, on 429/5xx/timeout. Backoff 1 s/2 s/4 s ± 20% jitter; on 429, waits the server's reset time (max 60 s). Other 4xx: no retry. | Same, plus slowing down when `r` (remaining) is under 20 |
| User-Agent | `ai-intelligence-platform/0.1 (local dev)`. Contains no personal data. | Same |
| Data dropped | `benchmarks`; endpoint latency/throughput/uptime (terms question open) | `downloads`, `likes`, `siblings`, `spaces`, `widgetData`, README text |
| Attribution | "Model data: OpenRouter (retrieved …)" | "Metadata: Hugging Face model card by {author} (retrieved …)" plus a link to the card |

---

## 8. API endpoints (`/api/v1`)

**Public reads** are bound to `localhost`.

| Method & path | Returns |
|---|---|
| `GET /models` | Paged models. Filters: `q`, `creator`, `provider`, `inputModality`, `outputModality`, `minContext`, `openness`, `hasEndpoints`, `source` (openrouter/huggingface), `kind`, `includeNotSeen`. Sort: name / updated / context. `page`, `size` (1–100). |
| `GET /models/{id}` | Model with creator, resolved fields **with their source**, variants, lineage, modalities and endpoint count. A merged id redirects to its survivor. |
| `GET /models/{id}/variants` | Variants (Hugging Face repos, API listings…) with license, parameters, format |
| `GET /models/{id}/lineage` | Parents and children |
| `GET /models/{id}/endpoints` | Endpoints with current prices |
| `GET /models/{id}/provenance` | All claims, current and historical, per field and source, plus conflicts |
| `GET /organizations`, `GET /organizations/{id}` | Creators and providers, with model counts |
| `GET /providers`, `/providers/{id}`, `/providers/{id}/endpoints` | Provider directory |
| `GET /endpoints/{id}`, `/endpoints/{id}/price-history` | Endpoint, current prices, price history |
| `GET /sources` | Sources, attribution, last successful sync per job |

**Admin** routes require the credentials in `.env`:

| Method & path | Does |
|---|---|
| `GET /admin/sources` | Full registry including reuse status |
| `POST /admin/sources/{source}/jobs/{job}/runs?dryRun=&force=` | Start a run → 202 + run ID (409 if running) |
| `GET /admin/sync-runs`, `/admin/sync-runs/{id}`, `/admin/sync-runs/{id}/items` | Progress, counts, problems |
| `POST /admin/sync-runs/{id}/cancel` | Cooperative cancel |
| `GET /admin/identity-candidates?status=pending` | "Possibly the same model" list with evidence |
| `POST /admin/identity-candidates/{id}/confirm` / `…/reject` | Your decision; confirm performs a logged merge |

Also: `/actuator/health` and Swagger UI at `/swagger-ui.html`.

Errors use one shape, `{code, message, requestId}`:

| Status | Code | When |
|---|---|---|
| 400 | `VALIDATION_ERROR` | Bad parameter |
| 401 | `UNAUTHORIZED` | Admin route without credentials |
| 404 | `NOT_FOUND` | Unknown ID |
| 409 | `SYNC_ALREADY_RUNNING` or `CANDIDATE_ALREADY_DECIDED` | Conflict with current state |
| 500 | `INTERNAL_ERROR` | Unexpected error. No stack trace is returned. |

---

## 9. Folder and file structure

New items only. `docs/`, `prompts/` and `templates/` stay.

```text
ai-intelligence-platform/
├── .gitignore  .gitattributes          # .env, target/, logs, IDE files ignored; line endings fixed
├── .env.example                        # every setting with a placeholder + comment (no real values)
├── README.md                           # updated: native local setup, no Docker
├── scripts/
│   ├── db/create-local-databases.sql   # YOU run once in psql as postgres (role + 2 databases)
│   ├── db/README.md                    # what the script does, line by line
│   ├── start-postgres.ps1              # start/stop/status of your PostgreSQL via pg_ctl
│   └── capture-fixtures.ps1            # manual re-capture of anonymous samples (never in tests)
└── backend/
    ├── pom.xml  mvnw  mvnw.cmd  .mvn/
    └── src/main/java/com/aiplatform/
        ├── PlatformApplication.java
        ├── common/      api/(ApiError, GlobalExceptionHandler, PageResponse)
        │                web/RequestIdFilter   http/(HttpClientConfig, RetryingHttpExecutor,
        │                RateLimitHeaders)     time/ClockConfig
        ├── config/      SecurityConfig, AppProperties, AsyncConfig (bounded executor)
        ├── sources/     Source*, SyncRun*, SyncJob (interface), SyncOrchestrator, SyncProgress,
        │                StaleRunRecovery, PayloadSanitizer, SourceRecordWriter, ClaimWriter,
        │                api/(AdminSourceController, AdminSyncRunController, dto/)
        ├── catalogue/   organization/ model/ variant/ lineage/ provider/ endpoint/ price/
        │                vocab/(Modality, PriceComponent, PriceUnit, VariantType, …)
        │                api/(Model-, Organization-, Provider-, Endpoint-, SourceInfoController, dto/)
        ├── identity/    IdentityResolver (rules 1–3), OrganizationMatcher (rule 5),
        │                CandidateDetector (rule 4), ModelMergeService, FieldPrecedence,
        │                api/AdminIdentityController
        └── integrations/
            ├── CatalogueSourceAdapter.java          # the one interface every source implements
            ├── openrouter/  OpenRouterClient, dto/, OpenRouterNormalizer, PriceParser, ModelIdParser,
            │                OpenRouterProvidersJob, OpenRouterModelsJob, OpenRouterEndpointsJob
            └── huggingface/ HuggingFaceClient (cursor via Link header), dto/, HuggingFaceNormalizer,
                             LicenseExtractor, BaseModelTagParser, PipelineTagModalityMap,
                             HuggingFaceModelsJob, HuggingFaceLinkedReposJob
    └── src/main/resources/
        ├── application.yml   application-local.yml   application-test.yml
        ├── catalogue/hf-allowlist.yml               # organizations + pipeline tags (P-11)
        ├── catalogue/organization-aliases.yml       # approved cross-source org mappings (rule 5)
        └── db/migration/
            V1__sources_and_sync_runs.sql      V2__organizations_and_providers.sql
            V3__models_variants_lineage.sql    V4__external_ids_and_source_records.sql
            V5__field_claims_and_identity.sql  V6__endpoints_and_prices.sql
            V7__seed_sources.sql
    └── src/test/
        ├── java/com/aiplatform/…            # see §11
        │   └── support/TestDatabase.java    # connects to aiplatform_test, safety guard, clean+migrate
        └── resources/fixtures/openrouter/… huggingface/…   # trimmed real samples, benchmarks removed
```

---

## 10. Implementation sequence

Each slice ends with tests run and **exact commands and results reported**. ⏸ = I stop for your review.

| # | Slice | Done when |
|---|---|---|
| 1 | **Foundation:** `git init`, ignore files, `.env.example`, DB scripts, Maven skeleton, health endpoint, `TestDatabase` guard, version pins (springdoc/WireMock checked) | App starts against `aiplatform`; `mvnw.cmd verify` passes; the guard refuses a non-`_test` database |
| 2 | **Schema** V1–V7 | Clean `aiplatform_test` → all migrations apply; constraint tests pass. ⏸ **Walk through the schema with you in `psql`** |
| 3 | **Sync engine:** runs, progress, lock, recovery, retry/rate-limit, sanitizer, source records, claims | Unit and integration tests for each pass |
| 4 | **OpenRouter providers + models:** organizations, models, `api_listing` variants, aliases, routers, modalities | Sync twice → 0 new rows; 2nd run all "unchanged" |
| 5 | **OpenRouter endpoints + prices:** offering variants, tiers, `"-1"`, history, stale-only refetch, throttle, cancel | Partial failure → `partially_succeeded`. ⏸ **First real OpenRouter run** (free, ≈15 min), you watching |
| 6 | **Hugging Face client + models job:** allow-list, dry run, cursor pagination, rate-limit headers, license/params/languages | Fixture tests for pagination, 429, license origins, gated |
| 7 | **Identity resolution:** rules 1–5, lineage, candidates, merge + log, field precedence | Order-independence test (OpenRouter→HF ≡ HF→OpenRouter); no duplicate identities |
| 8 | **Hugging Face linked-repos job** + ⏸ **first real Hugging Face dry run**: you approve the counts, then the real import, then we review candidates together | Real data imported; candidate list reviewed |
| 9 | **Read API:** all routes in §8 with filters, paging, provenance | API tests for filters, paging edges, 400/404, merged-id redirect |
| 10 | **Admin API + security:** auth, sync and candidate routes, request IDs | 401 without credentials; secret-leak log test passes |
| 11 | **Docs:** README (native setup), `DATA_DICTIONARY.md`, ARCHITECTURE/DATABASE_DESIGN/API_DESIGN updated, implementation log | You can run everything from the README alone. ⏸ **Phase 1 review** |

---

## 11. Testing strategy (no Docker)

| Level | How it runs | Covers |
|---|---|---|
| **Unit** (`*Test`) | `mvnw.cmd test` with **no database or network** | Price parsing (`"-1"`, `"0"`, tiers, garbage); id/alias/variant parsing; `base_model` tag parsing; license extraction; pipeline-tag mapping; sanitizer; precedence; retry/backoff with a fake clock; rate-limit header parsing |
| **Adapter** (`*Test`) | WireMock in-process | 200, OpenRouter `links.next`, Hugging Face `Link` cursor, 429 + reset headers, 500 → retry → OK, timeout, malformed JSON, missing fields |
| **Integration** (`*IT`) | `mvnw.cmd verify` against **local `aiplatform_test`** | Migrations from empty. Idempotency (sync twice). Order independence. Unchanged payload → no writes. Removed → `not_seen`. Price/claim history. Concurrent start → 409. Crash recovery. Merge re-pointing. |
| **API** (`*IT`) | MockMvc + `aiplatform_test` | Filters, sort, paging, validation, 404, redirects of merged ids, admin 401 |
| **Safety** | Unit + IT | No `benchmarks` key in any stored payload; no password/token/`Authorization` value in logs |

**Test database safety:**
- Tests refuse to run unless the database name ends in `_test` and the host is `localhost`.
- The schema is rebuilt once per test run and tables are emptied between tests.
- Your `employees` database and the dev `aiplatform` database are never touched.

If PostgreSQL isn't running, unit tests still pass. Integration tests stop with the message "Start PostgreSQL: see scripts/start-postgres.ps1". **No test calls the real internet.**

---

## 12. Acceptance criteria

1. Following the README, without Docker, the backend starts against native PostgreSQL 18.
2. All jobs run from the admin API and fill the catalogue from free anonymous calls ($0):
   - all 734 OpenRouter models, providers, endpoints and prices
   - Hugging Face models from linked repos and approved organizations
3. Re-running any job creates **0 new rows**; a second endpoints run only refetches changed or stale models.
4. **No duplicate model identities:** every OpenRouter model with `hugging_face_id` and its Hugging Face repo resolve to one model. The order-independence test passes.
5. Hugging Face-only models exist with zero endpoints and show license, parameters and openness with their source.
6. Every displayed field shows its source and retrieval time, and conflicting values remain visible.
7. Aliases, offering variants, tiered prices, `"-1"` prices and missing values are handled as in §6.3.
8. **No Artificial Analysis data anywhere in the database**, including raw payloads (tested).
9. Progress and per-item errors are visible during and after runs; cancel works; one bad item → `partially_succeeded`.
10. Admin routes reject missing credentials; no secret appears in code, logs or git.
11. `mvnw.cmd verify` passes; unit tests also pass with no database.
12. Documentation and the implementation log are updated.

---

## 13. Future sources: why no major restructuring is needed

The core tables only know neutral concepts: organization, model, variant, provider, endpoint, price, claim, external id. Each source is a new **row in `sources`** plus a new **adapter class**.

| Future source | Schema impact | How it fits |
|---|---|---|
| **Direct provider** (e.g. a provider's own API) | None to core tables; adds `id_type` values | New `sources` row (`direct_provider_api`) and adapter. Its models become **endpoints** with `access_source` = that provider (alongside the OpenRouter route to the same model), priced in `endpoint_prices`. Provider model names → `external_ids`; matching uses the same rules, with unclear ones going to your review list. |
| **Ollama** (local) | **Additive:** a `runtime_instances` table (your registered local servers) in a later phase | Each Ollama server is a `provider` (`local_runtime`). Pulled models (e.g. `qwen3:14b`) become `weights_quantized` variants (format gguf, quantization from Ollama's model details), served by `endpoints` with no prices. A link to the canonical model is made when evidence exists; otherwise it's a candidate. |
| **vLLM** (local/self-hosted) | Same as Ollama | vLLM's OpenAI-compatible `/v1/models` usually reports the **Hugging Face repo id**, which matches an existing variant directly by explicit id (rule 1). |
| Local benchmarks, telemetry | **Additive** tables (hardware profiles, benchmark runs, telemetry samples) | Point at `endpoints`/`model_variants`; the catalogue is unchanged |

Controlled vocabularies are `TEXT` columns with `CHECK` lists, so adding a value (e.g. a new `id_type`) is a one-line migration.

---

## 14. Extra work the Hugging Face integration introduces

Compared with an OpenRouter-only catalogue, Hugging Face adds:

1. **Variant layer and lineage:** `model_variants`, `model_lineage`, and `base_model` tag parsing (finetune vs quantized vs adapter).
2. **Identity resolution:** matching rules 1–5, a candidate review list, merges with an audit log and redirects, and an order-independence guarantee. **This is the biggest addition.**
3. **Field-level claims and precedence** across two sources, with conflict visibility.
4. **Selection policy:** allow-list config, pipeline-tag filters, exclusion of derivatives, and a dry-run mode.
5. **A different API style:** cursor pagination in HTTP headers, the `expand[]` field selection, and the `RateLimit` header format.
6. **License handling:** three places a license can appear, `other` licenses with a name and link, and gated repos.
7. **Respecting creators' content:** README text is not copied; we link to the card and attribute the author.
8. **More fixtures and tests:** list pages, lineage cases, licenses, merges, order independence.
9. **Three more slices** (6–8) and **one more review stop** (the dry run and candidate review). Phase 1 grows from **Medium to Large**.

---

## 15. Before implementation: tasks for you

### Decisions

- [ ] **Approve this revised plan.**
- [ ] **P-11:** approve or edit the Hugging Face allow-list (§5) and pipeline tags.
- [ ] **P-12:** approve the identity rules (§4.3), especially rule 2, auto-linking exact `namespace/name` matches.
- [ ] **P-13:** approve the local test database approach (§11).

### Actions only you can do (I'll explain every step when we get there)

| # | Task | Why it's yours | How |
|---|---|---|---|
| 1 | **Start PostgreSQL.** Either start it manually each session (simplest), or register it as a Windows service so it starts automatically. | It's your system, a service needs administrator rights, and another project's data lives there | Manual: `& "C:\Program Files\PostgreSQL\18\bin\pg_ctl.exe" start -D "C:\Program Files\PostgreSQL\18\data"`. I can run this for you if you approve, since it needs no password. A service needs admin PowerShell; I'll give exact steps if you choose it. |
| 2 | **Create the app's database role and 2 databases** | Needs the `postgres` superuser password, which only you know | In slice 1 I write `scripts/db/create-local-databases.sql` and explain each line. You run `psql -U postgres -f scripts\db\create-local-databases.sql`. It creates role `aiplatform_app` (not a superuser) and databases `aiplatform` and `aiplatform_test`. You set the role's password at a **hidden prompt** (`\password`), never in chat or in a file. |
| 3 | **Create `.env`** from `.env.example` and fill in the DB password from step 2 and an admin password you choose | Secrets stay on your machine only | Copy the file and edit it in VS Code. `.env` is git-ignored. |
| 4 | Review points ⏸ in slices 2, 5, 8 and 11 | Learning and approval | About 20–30 minutes each |
| — | *FYI:* Docker Desktop is installed but unused. Uninstalling it is your choice; nothing here depends on it. | | |

### Sources
[Spring Boot system requirements](https://docs.spring.io/spring-boot/system-requirements.html) · [Spring Boot v4.1.0 requirements](https://github.com/spring-projects/spring-boot/blob/v4.1.0/documentation/spring-boot-docs/src/docs/antora/modules/ROOT/pages/system-requirements.adoc) · [Spring Boot 4.1.3](https://spring.io/blog/2026/11/20/spring-boot-4-1-3-available-now/) · [Spring Boot 4.2.0](https://spring.io/blog/2026/11/19/spring-boot-4-2-0-available-now/) · [springdoc-openapi](https://github.com/springdoc/springdoc-openapi) · [Flyway PostgreSQL](https://documentation.red-gate.com/fd/postgresql-database-277579325.html) · [HF Hub rate limits](https://huggingface.co/docs/hub/en/rate-limits) · [HF search guide](https://huggingface.co/docs/huggingface_hub/en/guides/search) · [OpenRouter Models API](https://openrouter.ai/docs/api/api-reference/models/list-all-models-and-their-properties)
