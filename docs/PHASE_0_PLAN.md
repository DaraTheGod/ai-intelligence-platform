# Phase 0 Plan: AI Intelligence, Development & Research Platform

**Status:** Proposal, awaiting the product owner's approval. No application code has been written.
**Prepared:** 2026-12-01, following `prompts/00_planning_only.md`.
**Evidence:** `docs/SOURCE_REVIEW_LOG.md`. **Proposed decisions:** `docs/DECISIONS.md` (P-1 to P-10).

---

## 1. Understanding of the project

The platform has three connected parts:

- **Intelligence:** a trustworthy catalogue of models, providers and endpoints, with prices and benchmarks. Every value shows where it came from and when.
- **Development:** test those models from one playground, through the backend, with the cost visible before each run.
- **Research:** reproducible experiments, RAG evaluation, benchmarks of local models (Ollama/vLLM), and eventually a properly reviewed Khmer benchmark.

The value is the connection between them: **find a model → test it → evaluate it on your own data.** The Khmer benchmark and local-hardware benchmarking are the most distinctive parts, and also the slowest to build.

### Contradictions found in the docs

1. The README's Phase 1 includes a "simple catalog screen", but `prompts/01` and `ROADMAP.md` leave the frontend out of Phase 1.
   **Proposal:** keep Phase 1 backend-only and check it through the OpenAPI/Swagger page.
2. The MVP includes a "user workspace", which needs sign-in. `DECISIONS.md` still asks whether accounts are needed at all. This must be decided before Phase 3.
3. `DATABASE_DESIGN.md` gives each endpoint a single `source_id`. That conflicts with the rule that each field records its own source.
4. The schema stores prices per million tokens. OpenRouter actually reports **USD per token, as text** (e.g. `"0.00003"`), and also lists image, request, cache-read/write and reasoning prices.

---

## 2. External services and data sources (verified 2026-12-01)

| Source | What was verified | Can we use it? |
|---|---|---|
| **OpenRouter catalogue** | `GET /api/v1/models`: pages of up to 1000. **Returns only text-output models unless `output_modalities=all` is passed.**<br>`/models/{author}/{slug}/endpoints`: per-provider price, context, quantization, uptime. Latency only appears when authenticated with a key.<br>`/providers`: no prices. | ⚠️ **Unclear.** The terms ban scraping the site and treat their data as "Materials", usable only "as expressly authorized". Reading it through the official API for a private prototype is reasonable. **Showing it publicly needs OpenRouter's permission.** |
| **OpenRouter inference** | `usage.cost` in each response; `/generation?id=` for cost details; per-key spend limits through `POST /api/v1/keys`. | ⚠️ The terms ban "**reselling API access** … or developing a **competing service**". That is a real risk for a public gateway that runs on one shared platform key. |
| **Hugging Face Hub** | Limits are counted per 5-minute window (500 anonymous, more with a token). A 429 response tells you when to retry. | ✅ For selected fields, with attribution. Model cards belong to their uploaders under each repo's own license. |
| **Artificial Analysis** | Free tier: 100 requests/day, "**Internal use only; no redistribution**".<br>Pro: $417/month, "restricted external use".<br>Redistribution needs a quoted Commercial package.<br>Their site terms forbid building a "similar or competitive" product. | ❌ **Do not integrate.** Link to them instead. OpenRouter's model data also contains AA index scores, so don't redisplay those either. |
| **LiveBench** | The README says leaderboard results are CC BY 4.0 and the code is Apache-2.0. The LICENSE file did not load. | 🟡 Best candidate for a first external benchmark, once the license is confirmed. |
| **LMArena** | Prompt datasets are CC BY 4.0. The leaderboard dataset's license is not confirmed. | 🟡 Not yet. |

### Evaluation frameworks

| Framework | License, version | Fit | Recommendation |
|---|---|---|---|
| **Inspect AI** | MIT, v0.3.292 | Works with OpenRouter directly; general task and agent evals | **Use first** (Phase 4) |
| **Ragas** | Apache-2.0, v0.4.4 | RAG-specific metrics. **Sends usage data by default**; switch it off with `RAGAS_DO_NOT_TRACK=true`. | Phase 5, RAG module |
| **LM Eval Harness** | MIT, v0.4.13 | Over a chat API it can only run tasks where the model writes an answer. Multiple-choice tests like MMLU need a server that returns token probabilities, such as vLLM. | Phase 5, vLLM module |
| **DeepEval** | Apache-2.0, v4.3.6 | **Sends usage data by default**, reads `.env` files on its own, and pushes toward its paid cloud. | Skip for now |

---

## 3. Recommended architecture

The agreed stack stays: Next.js, Spring Boot, a Python FastAPI service, PostgreSQL and Docker Compose. Only how and when each piece is used is tightened:

- **One Spring Boot application, organised in modules:** `catalogue`, `sources/sync`, `gateway`, `workspace`, `experiments`.
  In plain terms: one program to run, with internal walls between parts so any of them could be split out later. An automated test can enforce those walls.
- **Flyway** applies numbered, versioned database changes.
- **Python service only from Phase 4**, when the evaluation libraries actually need it. Building it earlier would be infrastructure nothing uses.
- **No Redis or Kafka.** Long-running jobs live in a PostgreSQL `jobs` table that a worker picks up. That is enough at this scale.
- **Sync flow:** admin action → fetch from the source → store the raw response's hash and timestamp → normalize → update the database rows → write a report of the sync run. Re-running gives the same result, with no duplicates.

### Reuse vs build

- **Reuse:** OpenRouter (catalogue and inference), Hugging Face metadata, Inspect AI, Ragas, lm-eval, the Ollama/vLLM APIs, Spring Security, Flyway.
- **Build ourselves:**
  - matching models, providers and endpoints across sources, with provenance for each field
  - the sync engine
  - cost guards
  - experiment storage
  - the RAG trace-import format
  - the local benchmark runner
  - the Khmer dataset, which is mostly human annotation work, not code

---

## 4. Database design review

What's missing or needs to change in `DATABASE_DESIGN.md`:

1. **`model_creators`** as a real table. Today the creator is free text, which blurs the creator/provider distinction the spec insists on.
2. **`model_external_ids`**: (source, external_id) → model. This holds the OpenRouter `id`, the `canonical_slug` and the `hugging_face_id`.
   Models from different sources are matched **only on explicit IDs, never by guessing from similar names.**
3. **`endpoint_prices`**: one row per price dimension (prompt, completion, image, request, cache…).
   - Each row keeps the original text, a NUMERIC value, the unit, the currency, and valid-from/valid-to dates, so price history is kept.
   - No floating-point numbers for money.
4. **`sync_runs`**: `API_DESIGN.md` mentions it, but the schema doesn't have it. It needs a status and per-item error counts.
5. **`source_snapshots`**: raw responses or their hashes.
6. **`field_conflicts`**: where two sources disagree, keep both values instead of overwriting one.
7. **Model variants** (OpenRouter's `:free`, `:nitro` etc.) need explicit handling, probably as endpoint attributes.
8. **Endpoint observations** (uptime, latency) go in a separate time-series table. Whether we may store OpenRouter's measurements is one of the open terms questions.
9. **Uniqueness rules:**
   - source records are unique on (source_id, external_id)
   - endpoints are unique on (provider_id, external_endpoint_id, variant)
10. **Added later:** `user_roles`, `spend_limits` and `audit_log` (Phase 3); `jobs` (Phase 4).

---

## 5. Main technical risks and how to handle them

| Risk | Mitigation |
|---|---|
| OpenRouter terms block a public catalogue or gateway | Keep the first releases private, use bring-your-own-key, and ask OpenRouter in writing before going public. |
| Accidental spending | Catalogue sync uses only free GET requests. Tests use saved fixtures. OpenRouter per-key spend limits. Confirmation before each paid run. |
| API keys leaking | Keys are encrypted on the backend with an app key held outside the database. Never logged, never sent to the browser. |
| SSRF (the server being tricked into calling a URL it shouldn't) through user-registered Ollama/vLLM URLs | Allow-list of addresses, block cloud metadata IPs, no automatic redirects. Local-only mode first. |
| Messy, conflicting data across sources | Provenance per field, stored conflicts, unknown values left null. |
| GPU telemetry on Windows | DCGM is Linux-only. Use `nvidia-smi` and mark anything else "unavailable". The RTX 3050 with 4 GB only runs small quantized models, so the local lab has to match that. |
| Khmer benchmark quality | It needs annotators and review rules. The schedule depends on people, not code. |
| No Java on the development machine | A JDK must be installed before Phase 1. |

---

## 6. Phases and complexity

| # | Phase | Complexity | Notes |
|---|---|---|---|
| 0 | Planning (this document) | S | Done once approved |
| 1 | Data Foundation: Docker Compose with Postgres, Flyway schema, OpenRouter (+ selected Hugging Face fields) sync, read APIs, tests | **M** | Backend only |
| 2 | Intelligence MVP: Next.js catalogue, detail, compare, freshness labels | M | |
| 3 | Development: sign-in, encrypted keys, OpenRouter playground, history, cost tracking | **L** | Most security-sensitive phase |
| 4 | Experiment Studio + Python service + Inspect AI | L | |
| 5a–f | RAG (L), Ollama (M), vLLM (M), GPU telemetry (M), Agents (L), Khmer (XL, mostly human work) | — | One module at a time |
| 6 | Research Hub and public release | XL | Needs the licensing questions answered first |

S = small, M = medium, L = large, XL = very large.

### Phase 1 acceptance criteria

These are from the roadmap, made concrete:

- `docker compose up` plus the documented steps runs the app.
- Running sync twice gives identical row counts.
- A fixture with missing fields stores nulls.
- A simulated 429 or timeout ends the run as `partially_succeeded` with a report.
- Every stored field traces back to its source and retrieval time.
- Normalization, duplicate and failure tests all pass.

A file-by-file Phase 1 plan follows once the questions below are answered.

---

## 7. Questions requiring the owner's decision

Every proposal here is also written in `docs/DECISIONS.md` as P-1 to P-10.

1. **Release mode.** Is the first version private/personal, or public multi-user?
   Recommended: **private, single-owner for Phases 1–3**, designed so other users can be added later.
2. **Who pays for inference?** Each user brings their own OpenRouter key, or one platform key for everyone?
   Recommended: **each user's own key**. It avoids the "reselling" clause and caps financial risk.
3. **Hugging Face in Phase 1?**
   Recommended: yes, but only selected fields, for models where OpenRouter already gives the Hugging Face ID.
4. **Development budget.** What maximum spend is acceptable for testing? Phase 1 itself costs **$0**: the catalogue endpoints are free GETs and the tests use fixtures.
   May Claude make a few **free, anonymous** GET calls to OpenRouter and Hugging Face to capture real response samples for tests?
5. **Approve P-3:** no Artificial Analysis integration, links only.

## 8. Waiting on the owner

- [ ] Answer questions 1–5.
- [ ] Install a Java JDK, or approve Claude installing **Temurin JDK 21 LTS** with `winget`.
- [ ] Optional now, needed by Phase 3: an OpenRouter account and key. Never paste the key into chat; it goes into a local `.env` file.
- [ ] Optional, before any public launch: manually read Artificial Analysis's Data Platform Terms PDF, which could not be machine-read. Claude can draft a permission request to OpenRouter.

## Sources

- OpenRouter: [Terms](https://openrouter.ai/terms) · [Models API](https://openrouter.ai/docs/api/api-reference/models/list-all-models-and-their-properties) · [Limits](https://openrouter.ai/docs/api_reference/limits) · [Pricing](https://openrouter.ai/pricing) · [Data API](https://openrouter.ai/docs/cookbook/administration/data-api)
- Hugging Face: [Rate limits](https://huggingface.co/docs/hub/en/rate-limits) · [Terms](https://huggingface.co/terms-of-service)
- Artificial Analysis: [Data API](https://artificialanalysis.ai/data-api) · [Docs](https://artificialanalysis.ai/data-api/docs) · [Terms of Use](https://artificialanalysis.ai/terms-of-use)
- Benchmarks: [LiveBench](https://github.com/LiveBench/LiveBench) · [LMArena leaderboard dataset](https://huggingface.co/datasets/lmarena-ai/leaderboard-dataset)
- Frameworks: [Ragas](https://pypi.org/project/ragas/) · [DeepEval](https://pypi.org/project/deepeval/) · [DeepEval privacy](https://deepeval.com/docs/data-privacy) · [lm-eval API guide](https://github.com/EleutherAI/lm-evaluation-harness/blob/main/docs/API_guide.md) · [Inspect AI](https://pypi.org/project/inspect-ai/) · [Inspect AI providers](https://inspect.aisi.org.uk/providers.html)
