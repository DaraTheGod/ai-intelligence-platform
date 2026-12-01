# API (implemented in Phase 1)

**Base:** `http://127.0.0.1:8080/api/v1`. The server listens on localhost only (private setup, P-1).
- Interactive explorer: `/swagger-ui.html`; OpenAPI description: `/v3/api-docs`.
- Every response carries `X-Request-Id`.

## Conventions
- **Errors** always look like `{"code", "message", "requestId"}`:

  | Status | Code |
  |---|---|
  | 400 | `VALIDATION_ERROR` |
  | 401 | unauthorized admin call |
  | 404 | `NOT_FOUND` |
  | 409 | `SYNC_ALREADY_RUNNING`, `SYNC_NOT_ALLOWED`, `CANDIDATE_ALREADY_DECIDED` |
  | 500 | `INTERNAL_ERROR` (no stack traces) |

- **Paging:** `page` (0+), `size` (1–100, default 20) → `{items, page, size, totalItems, totalPages}`.
- **Unknown values are `null`**, never 0 or "".
- **Prices** are exact decimal **text** (`"0.00000006"`) plus the source's original text (`rawValue`).
  - `variable: true` means "price varies" (OpenRouter `"-1"`).
  - `unit: "unknown"` when the source doesn't document it.
  - `tierConditions` holds time-of-day conditions exactly as received (not interpreted, P-14).
- **Merged models** answer `308` with `Location` pointing to the surviving model.

## Public read routes (GET)
| Route | Returns |
|---|---|
| `/models` | Paged models. Filters: `q`, `creator`, `provider`, `inputModality`, `outputModality` (text/image/audio/video/file/embeddings/other), `minContext`, `openness`, `hasEndpoints`, `kind` (model/router; **routers excluded by default**), `source` (openrouter/huggingface), `includeNotSeen`, `sort` (name/updated/context) |
| `/models/{id}` | Model, external identifiers (with match method), attribution per source with last retrieval time |
| `/models/{id}/variants` | OpenRouter listings and Hugging Face weights variants (license + origin, parameters + origin, gated, …) |
| `/models/{id}/lineage` | Parents/children (finetune, merge, …) with evidence |
| `/models/{id}/endpoints` | Endpoints with current exact prices (`includeNotSeen`) |
| `/models/{id}/provenance` | Every current and historical claim (source, JSON path, time) + disagreements between sources |
| `/organizations`, `/organizations/{id}` | Creators (and providers' companies) |
| `/providers`, `/providers/{id}`, `/providers/{id}/endpoints` | Provider directory and their endpoints |
| `/endpoints/{id}`, `/endpoints/{id}/price-history` | Endpoint with current prices; full price history |
| `/sources` | Sources, reuse status, attribution, last successful sync |

## Admin routes (HTTP Basic, `ADMIN_USERNAME`/`ADMIN_PASSWORD` from `.env`)
| Method & route | Does |
|---|---|
| `GET /admin/sources` | Registry incl. reuse status and notes |
| `GET /admin/jobs` | Available jobs (`openrouter/providers`, `openrouter/models`, `openrouter/endpoints`, `huggingface/models`, `huggingface/linked-repos`) |
| `POST /admin/sources/{source}/jobs/{job}/runs?dryRun=&force=` | Start a background run → **202** + `runId` + `Location`. Artificial Analysis → 409. Hugging Face real import still refused unless `import-approved=true` (DECISIONS #45). |
| `GET /admin/sync-runs?source=&status=`, `/admin/sync-runs/{id}`, `/admin/sync-runs/{id}/items` | Progress, counts, dry-run report, problems |
| `POST /admin/sync-runs/{id}/cancel` | Stops after the current item |
| `GET /admin/identity-candidates?status=pending\|confirmed\|rejected\|all` | Possible duplicates with evidence (P-12) |
| `POST /admin/identity-candidates/{id}/confirm` / `.../reject` (optional body `{"note": "..."}`) | Owner decision. Confirm = logged merge; reject = never suggested again |

The command-line runner (`--app.sync.cli-jobs=...`, see README) uses the same jobs.

## Later phases (not implemented)
Playground/inference, prompts, datasets and experiments: see `ROADMAP_REVISED.md` Phases 3–4.
