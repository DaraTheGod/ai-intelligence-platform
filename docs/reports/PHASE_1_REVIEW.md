# Phase 1 (Data Foundation): final review (2026-12-01)

**Status: ✅ Phase 1 complete** (updated 2026-12-01 after the Hugging Face import).
- All 11 slices, P-14, G1–G4 and automatic creator discovery are complete and tested.
- **Hugging Face import done:** 828 repos; see `2026-12-01_hf_import.md`.
- Phase 2 is not started. The push to GitHub waits for owner approval (#52).

## 1. Acceptance criteria (PHASE_1_PLAN.md §12)

| # | Criterion | Status | Evidence |
|---|---|---|---|
| 1 | Starts without Docker on native PostgreSQL 18 | ✅ | README steps; `java -jar …` against `aiplatform`; health UP |
| 2 | All jobs fill the catalogue from free anonymous calls | ✅ | OpenRouter: 601 models, 124 providers, 1,536 endpoints, 7,528 prices. Hugging Face: 828 repos (633 new models, 195 joined to OpenRouter models) |
| 3 | Re-running creates 0 new rows; endpoints refetch only changed/stale | ✅ | Real reruns: OpenRouter 0 new (1 genuine upstream change with history); Hugging Face 0 new / 0 changed twice; `IdentityResolutionIT`, `HuggingFaceSelectionIT` |
| 4 | No duplicate identities; order independence | ✅ | `IdentityResolutionIT` (same grouping/candidates/slugs in both orders); renamed-repo fix found by the real dry run |
| 5 | Hugging Face-only models with license/params/openness and source | ✅ | `IdentityResolutionIT`, `HuggingFaceSelectionIT`; real data: 742 public / 86 gated weights, licenses as stated, parameters for 786 of 828 |
| 6 | Every displayed field shows source and time; conflicts visible | ✅ | `/models/{id}/provenance`, attribution in `/models/{id}`; `field_conflicts_v` |
| 7 | Aliases, offerings, tiers, "-1", time-of-day tiers, missing values | ✅ | Real sync report; `PriceParserTest`, `OpenRouterEndpointsSyncIT` |
| 8 | No Artificial Analysis data anywhere | ✅ | 3 layers (sanitizer, DB CHECKs, link-only source); real integrity check = 0 |
| 9 | Progress and per-item errors; cancel; partial success | ✅ | `SyncOrchestratorIT`, admin `/sync-runs/{id}/items` |
| 10 | Admin routes need login; no secrets in code, logs or git | ✅ | `AdminApiIT`, `SecurityConfigTest`; leak scans = 0; history scan before the first push |
| 11 | `mvnw verify` passes; unit tests run without a database | ✅ | **106 unit + 90 integration, BUILD SUCCESS** (latest run) |
| 12 | Docs and implementation log updated | ✅ | README, API_DESIGN, DATA_DICTIONARY, SCHEMA_WALKTHROUGH, ARCHITECTURE/DATABASE_DESIGN notes, reports, IMPLEMENTATION_LOG |

## 2. Changes against the original plan (all documented)
- No advisory lock: the database's one-active-run index guarantees the same.
- Command-line sync runner added (needed before the admin API existed).
- V8 added (P-14, owner-approved) after the real sync found time-of-day price tiers.
- Hugging Face split into dry run first, then import behind an approval flag; renamed-repo handling added.
- Download counts used only for the D-2 selection; never stored.
- G1–G4 and automatic creator discovery added (DECISIONS #56–57); the `linked-repos` job merged into `models`.
- V9 (data only): clear `~hf` marker for conflict models (#59).

## 3. Known limitations and follow-ups
- **1 identity conflict waits for the owner:** Voxtral (named by two OpenRouter models). The predicted Llama conflicts did not occur (G3).
- **Creator aliases:** only 2 verified (deepseek, perplexity); the others stay unmapped by rule (D-1).
- **Time-of-day tiers:** stored from the next endpoints refresh (≥24 h after the last one, or forced).
- **Live endpoint figures** (uptime/latency) are not stored (terms question), and OpenRouter endpoint `status` is stored raw (meaning undocumented).
- **Modality key:** two unknown words in one direction would collide on the `model_modalities` key. This doesn't occur in current data; it's logged if it ever does.
- **Every run re-requests the ~100 OpenRouter-named repos** that no listing returns (about 1 minute; free; within rate limits). It could be cached later.
- **Syncs are manual** until Phase 2 adds scheduling (#54).
- **Mockito notice** about future JDKs (harmless); the Flyway parent POM private-feed 401 warning is harmless.
- **Public release blockers** (Phase 6): OpenRouter/Hugging Face data-reuse review (DECISIONS #33).

## 4. Owner decisions
1. **Approve the GitHub push** of the Phase 1 commits (#52).
2. Whenever convenient: the Voxtral conflict (merge or reject), via `/api/v1/admin/identity-candidates`.
3. Optionally: any unmapped creator alias you consider sufficiently evidenced.
