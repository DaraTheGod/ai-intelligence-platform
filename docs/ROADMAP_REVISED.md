# Revised six-phase roadmap (proposal)

**Status:** ✅ **Approved 2026-12-01 as the working roadmap** (DECISIONS #46). Phase 1 remains the current priority. **Phase 2 does not start without explicit owner approval.** Paid activities need separate budget approval.
**Prepared:** 2026-12-01, from the Phase 1 work so far and `AA_GAP_ANALYSIS.md`.

**What changed vs. the original roadmap:**
- It keeps the same six phases and the "one approved phase at a time" rule.
- It adds the Artificial Analysis-inspired capabilities you asked about: automated sources, synchronization, benchmark evaluations, performance testing, intelligence scoring, historical data and dashboards. Each is placed where the data to support it exists.
- **Every paid activity is behind a budget cap and your approval.**

Complexity: S = small, M = medium, L = large, XL = very large.

---

## Phase 1: Data Foundation (in progress, L)

**Done so far:**
- Schema (V1–V8)
- Sync engine
- OpenRouter providers / models / endpoints / exact prices with history (real data: 601 models, 1,536 endpoints)
- Time-of-day price tiers
- Identity rules (P-12) with order independence, merges and candidates
- Hugging Face client and dry run (real dry run done)

**Remaining before Phase 1 is finished:**

| Item | Notes |
|---|---|
| Hugging Face import (after D-1…D-3) | Plus a post-import report and review of identity candidates |
| Slice 9: read API | Models, variants, lineage, endpoints, prices and price history, provenance, organizations, providers, sources |
| Slice 10: admin API + security | Start/cancel syncs, run progress, identity candidates confirm/reject |
| Slice 11: docs | README, data dictionary, ARCHITECTURE / DATABASE_DESIGN / API_DESIGN updated; ⏸ Phase 1 review |

**Acceptance:** the original Phase 1 criteria plus the Hugging Face integrity report.

---

## Phase 2: Intelligence MVP + dashboards v1 + automated sync (M–L)

**Goal:** a usable private catalogue UI on top of trustworthy, refreshed data.

- **Dashboards (Next.js):**
  - catalogue with search and filters (modality, openness, provider, context, source)
  - model, provider and endpoint pages
  - side-by-side compare
  - freshness and source labels everywhere; unknown shown as unknown
- **Historical data v1:** price-over-time charts (incl. tiers and time-of-day conditions shown raw), and catalogue timelines (new / changed / not seen).
- **Automated synchronization** (*decision:* cadence, changing P-8):
  - a small scheduler on the existing engine; suggestion: models/providers daily, endpoints every few days, Hugging Face weekly
  - a run history page, and a notification on failure
- **Generated changelog** from claim and price history.
- **Cost:** $0 (anonymous catalogue calls only).
- **Acceptance:** every figure is traceable to source and time; filters work with paging; scheduled runs are idempotent and visible.

## Phase 3: AI Development: gateway, playground, performance probes v1 (L)

**Goal:** test models through one interface with your own key (P-2), and start measuring performance ourselves.

- Gateway and playground (BYOK), saved prompts, request history, usage and cost (estimated vs provider-reported).
- **Performance probes v1 (own measurements):**
  - TTFT, output speed, end-to-end time and errors recorded for every playground run
  - an **on-demand probe** for a shortlist, with fixed prompts at 2–3 sizes
  - each probe records region, time, prompt-set version and sample size
- **Budget guard:** the cost estimate is shown before every paid action, with daily and monthly caps (*decision:* amounts).
- **Acceptance:** keys never reach the browser; every paid request is explicit; measured values are clearly "measured by us, n = …".

## Phase 4: Evaluation engine: benchmark evaluations (L)

**Goal:** reproducible benchmark evaluations of our own.

- Python evaluation service with **Inspect AI** (P-5).
- Datasets with versions, experiment configs, repeats, pass@k, per-item results, judge labelling, reproducibility metadata.
- **Benchmark registry** with methodology pages (`templates/benchmark_methodology_template.md`).
- **First suite:** small, open-licensed datasets on a shortlist of models, under a per-run budget cap (*decision:* datasets, models, cap).
- **External results:** only licensed sources (first candidate: LiveBench, P-4, after a license check), always labelled "external" and never mixed with ours.
- **Cost per task:** tokens used per item × exact endpoint price.
- **Acceptance:** a rerun with the same dataset/config/version reproduces within stated variance; partial failures visible; model-judged scores labelled.

## Phase 5: Specialized evaluation + scheduled performance testing (XL, one module at a time)

Each module needs its own approval (prompt 05). Candidates:

1. **Scheduled performance testing:** the Phase 3 probes on a schedule, building time series (medians, p90, error rates) with published methodology. *Decision:* cadence and budget.
2. **Local AI Lab (Ollama, then vLLM):** throughput vs concurrency, memory, GPU telemetry on your RTX 3050; hardware and runtime recorded. $0 inference cost. vLLM on Windows needs a check (WSL2?).
3. **RAG evaluation** (Ragas, telemetry off).
4. **Khmer / Southeast Asian benchmark:** human-reviewed datasets, annotator agreement, no ranking until documented (FEATURES N).
5. **Agent evaluation** (Inspect AI agent tasks; check for a Docker-free sandbox).

**Acceptance:** each module has methodology, test set, limitations and reproducibility metadata.

## Phase 6: Intelligence scoring, trends, research hub, public release (XL)

**Goal:** turn our accumulated results into transparent scores and, only if the terms allow, publish.

- **Intelligence score v1:** built only from our reproducible results (+ separated, licensed external results).
  - published formula and weights, confidence intervals, coverage per model
  - **versioned**: a new version never silently re-scores history
  - capability sub-scores (e.g. Khmer/multilingual, RAG faithfulness, coding)
- **Trends:** score history per version, performance and price trends, progress over time.
- **Transparent recommender** (FEATURES G).
- **Research hub:** private by default, opt-in sharing, moderation, takedown.
- **Public release gate:**
  - OpenRouter and Hugging Face data-reuse review and permission (DECISIONS #33)
  - security review
  - authentication
  - abuse and cost controls
  - optional public API only if the terms allow
- **Acceptance:** no score without methodology; no third-party data published without permission.

---

## Dependencies at a glance

```
Phase 1 data ──► Phase 2 dashboards/history/scheduled sync
                 Phase 3 gateway + probes ──► Phase 5 scheduled performance
Phase 3 ──► Phase 4 evaluations ──► Phase 5 modules ──► Phase 6 scores/trends/public
```

## Decisions needed to approve this roadmap

1. Adopt this revised roadmap (replacing `ROADMAP.md` after approval)?
2. Phase 2: approve automated sync in principle (cadence decided at the Phase 2 plan)?
3. Budget model for Phases 3–5 (caps decided per phase)?
4. Keep human-vote arenas (image/video/speech) out of scope until after a public release?
