# Phase 1 (Data Foundation): final review (2026-12-01)

**Status:**
- All 11 implementation slices and P-14 are complete and tested.
- **One item is open by owner decision:** the Hugging Face import (DECISIONS #45). It waits for the owner's choice of scope; see `2026-12-01_hf_thresholds_and_aliases.md`.
- Phase 2 is not started (DECISIONS #46). Nothing was pushed to GitHub in this round (#47).

## 1. Acceptance criteria (PHASE_1_PLAN.md §12)

| # | Criterion | Status | Evidence |
|---|---|---|---|
| 1 | Starts without Docker on native PostgreSQL 18 | ✅ | README steps; `java -jar …` against `aiplatform`; health UP |
| 2 | All jobs fill the catalogue from free anonymous calls | ✅ OpenRouter / ⏸ Hugging Face | OpenRouter: 601 models, 124 providers, 1,536 endpoints, 7,528 prices. Hugging Face: dry runs only, by owner decision |
| 3 | Re-running creates 0 new rows; endpoints refetch only changed/stale | ✅ | Real rerun: 0 new, 1 genuine upstream change with history, 0 endpoint requests; `IdentityResolutionIT` rerun test |
| 4 | No duplicate identities; order independence | ✅ | `IdentityResolutionIT` (same grouping/candidates/slugs in both orders); renamed-repo fix found by the real dry run |
| 5 | Hugging Face-only models with license/params/openness and source | ✅ code / ⏸ data | `IdentityResolutionIT`, `HuggingFaceLinkedReposIT`; real data after the import approval |
| 6 | Every displayed field shows source and time; conflicts visible | ✅ | `/models/{id}/provenance`, attribution in `/models/{id}`; `field_conflicts_v` |
| 7 | Aliases, offerings, tiers, "-1", time-of-day tiers, missing values | ✅ | Real sync report; `PriceParserTest`, `OpenRouterEndpointsSyncIT` |
| 8 | No Artificial Analysis data anywhere | ✅ | 3 layers (sanitizer, DB CHECKs, link-only source); real integrity check = 0 |
| 9 | Progress and per-item errors; cancel; partial success | ✅ | `SyncOrchestratorIT`, admin `/sync-runs/{id}/items` |
| 10 | Admin routes need login; no secrets in code, logs or git | ✅ | `AdminApiIT`, `SecurityConfigTest`; leak scans = 0; history scan before the first push |
| 11 | `mvnw verify` passes; unit tests run without a database | ✅ | **106 unit + 88 integration, BUILD SUCCESS** (latest run) |
| 12 | Docs and implementation log updated | ✅ | README, API_DESIGN, DATA_DICTIONARY, SCHEMA_WALKTHROUGH, ARCHITECTURE/DATABASE_DESIGN notes, reports, IMPLEMENTATION_LOG |

## 2. Changes against the original plan (all documented)
- No advisory lock: the database's one-active-run index guarantees the same.
- Command-line sync runner added (needed before the admin API existed).
- V8 added (P-14, owner-approved) after the real sync found time-of-day price tiers.
- Hugging Face split into dry run first, then import behind an approval flag; renamed-repo handling added.
- Download counts used only for the D-2 report; never stored.

## 3. Known limitations and follow-ups
- **Hugging Face import pending** the owner's scope decision (D-2/D-3). The 2 conflicts (`Llama-3.1-8B/70B-Instruct`) appear in the review list after the import.
- **Creator aliases:** only 2 verified (deepseek, perplexity); the others stay unmapped by rule (D-1).
- **Time-of-day tiers:** stored from the next endpoints refresh (≥24 h after the last one, or forced).
- **Live endpoint figures** (uptime/latency) are not stored (terms question), and OpenRouter endpoint `status` is stored raw (meaning undocumented).
- **Modality key:** two unknown words in one direction would collide on the `model_modalities` key. This doesn't occur in current data; it's logged if it ever does.
- **Linked repos renamed upstream** are re-requested under the old name on each run (a small extra cost; could be cached later).
- **Mockito notice** about future JDKs (harmless); the Flyway parent POM private-feed 401 warning is harmless.
- **Public release blockers** (Phase 6): OpenRouter/Hugging Face data-reuse review (DECISIONS #33).

## 4. Owner decisions needed to close Phase 1
1. **D-2 final import scope** (threshold choice, and whether to keep the two recommended exceptions).
2. **D-3 approval** to run that exact import, followed by the import report and identity review.
3. Optionally: individual approval of any unmapped creator alias you consider sufficiently evidenced.
4. Optionally: when to push the local commits to GitHub.
