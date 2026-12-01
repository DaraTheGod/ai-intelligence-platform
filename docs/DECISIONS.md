# Architecture and Product Decisions

## Confirmed working decisions
1. Product has three pillars: AI Intelligence, AI Development, AI Research.
2. Initial cloud inference integration is OpenRouter.
3. Frontend uses Next.js + TypeScript.
4. Main backend uses Java + Spring Boot.
5. PostgreSQL is the primary database.
6. Python + FastAPI is reserved for evaluation/ML workflows.
7. Begin as a modular monolith, not a microservice fleet.
8. Build in phases; do not implement the full navigation at once.
9. RAG evaluation, local AI benchmarking, and Khmer evaluation are differentiating areas to develop after the foundation.
10. No third-party benchmark data is assumed to be redistributable.

## Approved by the product owner: round 1 (2026-12-01)
11. **P-1 Release mode:** Phases 1–3 are a private, single-owner platform. The architecture stays extensible for future multi-user support.
12. **P-2 Inference payment:** bring your own key. The owner's own OpenRouter API key is used. There is no shared platform key and no resale of access.
13. **P-3 Artificial Analysis:** not integrated, not scraped, and its data is not redistributed. Its website may be used as a human reference and linked to. Artificial Analysis values embedded in OpenRouter responses (`benchmarks.*`) are removed **before anything is stored, including raw snapshots**.
14. **P-6 Hugging Face:** approved for selected model metadata, with attribution. Extended in round 2 (decision 26).
15. **Development budget:** Phase 1 costs $0. Any future paid API call or purchase needs explicit approval first.
16. **External test calls:** a few free, anonymous GET requests to OpenRouter and Hugging Face are approved for capturing test samples. No paid inference.
17. **Java:** Temurin JDK 21 LTS, installed with winget on 2026-12-01 (version 21.0.13.1).

## Approved by the product owner: round 2 (2026-12-01)
18. **Catalogue scope (A):** sync all OpenRouter models across all modalities (734 on 2026-12-01: text, image, audio, video, embeddings…). Modalities are categorized with a controlled vocabulary.
19. **Git (B):** local Git repository only for now. A private GitHub repository may be added later by the owner.
20. **Java package (C):** `com.aiplatform`.
21. **P-7 Phase 1 auth:** no user accounts in Phase 1. Admin routes are protected by local admin credentials read from `.env`.
22. **P-8 Sync trigger:** manual synchronization only. No scheduled jobs yet.
23. **P-10 Prices:** exact pricing is preserved (original string + NUMERIC + unit + currency), and price history is kept.
24. **Build and data access:** Maven (with the Maven Wrapper) and plain SQL through Spring `JdbcClient`. No ORM.
25. **Spring Boot version:** a stable release compatible with JDK 21, verified against official documentation. See `PHASE_1_PLAN.md` §2.
26. **Two initial catalogue sources:**
    - **OpenRouter** is the primary source for API-accessible models, providers, endpoints, prices and modalities.
    - **Hugging Face** is a model source in its own right: open-weight models (including ones not on OpenRouter), model metadata, model-card metadata and licenses.

    The catalogue must be:
    - **source-independent**, supporting models without API endpoints
    - **free of duplicate identities** across sources
    - **layered:** model identity, model variant/release, provider, and provider endpoint are kept separate
    - **source-attributed:** source-specific metadata, field provenance and timestamps are preserved, and OpenRouter and Hugging Face records stay distinguishable

    Long-term goal: coverage comparable to Artificial Analysis, without depending exclusively on OpenRouter. **No further sources in Phase 1 without owner approval.**
27. **No Docker:**
    - Docker Desktop/Engine is not required and is not used.
    - PostgreSQL 18 runs natively (the owner's existing installation). Next.js, Spring Boot and FastAPI run directly on the machine, and FastAPI uses a Python virtual environment.
    - Testcontainers is not used; integration tests use a dedicated local test database.
    - Docker compatibility may be added later as an option only.
    - This replaces the earlier "Docker Compose for local development" suggestion in README/ARCHITECTURE.
28. **Secrets:**
    - Secrets are kept only in the owner's local `.env` (git-ignored), and never in source code, logs or chat.
    - Claude never asks the owner to paste passwords or API keys into a chat.

## Approved by the product owner: round 3 (2026-12-01). Phase 1 plan revision 2 approved.
29. **P-11 Hugging Face selection:** the creator allow-list and pipeline filters (`text-generation`, `image-text-to-text`) in `PHASE_1_PLAN.md` §5 are approved. **A dry run must be shown to the owner, and the owner must approve its counts, before any real Hugging Face import.** Hugging Face audio/video coverage is out of Phase 1 unless scope is explicitly expanded.
30. **P-12 Identity matching, with safeguards:**
    - Explicit identifiers (OpenRouter `hugging_face_id`, Hugging Face `base_model` tags) may be auto-linked.
    - An exact normalized `namespace/name` match may be auto-linked **only if there is no conflicting evidence**, such as a different creator organization or conflicting current claims on identity-relevant fields. Otherwise it becomes a review candidate.
    - Uncertain matches and conflicting metadata go to the identity review list.
    - **Never auto-merge on name similarity alone.**
31. **P-13 Test database:**
    - Integration tests use a separate local `aiplatform_test` database.
    - Safety checks must refuse any database whose name does not end in `_test` and any non-local host, so the owner's `employees` database and the dev database `aiplatform` are never touched by tests.
32. **PostgreSQL startup:** started manually each session with `pg_ctl` (a helper script). No Windows service, no administrator changes.
33. **Standing confirmations:**
    - Docker stays unused and not required.
    - Phase 1 costs $0.
    - No paid requests and no additional installations without owner approval.
    - **OpenRouter data-reuse restrictions must be reviewed (and permission sought if needed) before any public or commercial release.**
34. Phase 1 plan revision 2 is approved, subject to items 29–33. Review stops (slices 2, 5, 8, 11) must not be skipped.

## Approved by the product owner: round 4 (2026-12-01)
35. **Slice 2 schema approved** (16 tables, V1–V7) after the walkthrough. Slice 3 may proceed.
36. **Base vs instruct:** base and instruct (and other further-trained) models are **separate models linked by `model_lineage`**. Same weights in a different package or listing (quantized, other format, another source's listing) are **variants**.
37. **GitHub:** private repository `origin` = `https://github.com/DaraTheGod/ai-intelligence-platform.git`. First push of `main` approved. The owner handles any Git Credential Manager sign-in. `.env` and secrets stay excluded.
38. **Attribution:** keep the `Co-Authored-By: Claude …` trailer in commits. Existing commits are not rewritten.
39. **Working mode:** Claude continues autonomously (implement, test, fix, commit completed slices) and asks only for approvals, credentials or genuine decisions. No unapproved paid services, installations or scope changes. Review stops remain.

## Approved by the product owner: round 5 (2026-12-01)
40. **P-14 approved:** migration V8 adds `endpoint_prices.tier_conditions` (JSONB). Time-of-day conditions (`utc_start`, `utc_end`, `utc_days`, …) are stored **exactly as received and not interpreted** while their meaning is undocumented. The condition becomes part of the one-current-price rule. Tests required.
41. **Phase 1 scope stays as approved.** Continue with slice 7. Phase 2 must not start, and existing decisions must not change, without owner approval.
42. **Required before Phase 1 finishes (for owner review):** a complete *Artificial Analysis-inspired feature gap analysis* and a *revised six-phase implementation roadmap*. They must cover automated data sources, synchronization, benchmark evaluations, performance testing, intelligence scoring, historical data and dashboard updates. Planning documents only; no implementation.

## Approved by the product owner: round 6 (2026-12-01)
43. **D-1 Creator aliases: verify before mapping.**
    - Each proposed alias is mapped only if official evidence (Hugging Face organization profile or another reliable official source) confirms it, with the source link recorded.
    - Unverified or uncertain pairs stay unmapped, including the 3 uncertain ones (recursive/RecursiveSI, meta/meta-models, baseten/baselabs) unless reliable evidence confirms them.
    - No organization merges based on similar names alone. Explicit repo↔model links work independently of aliases.
44. **D-2 Import scope: compare download thresholds first.**
    - A read-only dry run reports thresholds ≥1,000, ≥5,000 and ≥10,000 downloads. For each: eligible repos, retained per creator, linked to OpenRouter models, new Hugging Face-only models, conflicts/manual review, and derivatives excluded.
    - The report distinguishes: (1) Hugging Face repo availability, (2) OpenRouter inference availability, (3) direct-provider API availability, (4) local deployment possibility, (5) independently benchmarked.
    - **Downloads are not proof of quality or API availability.** The creator allow-list and derivative exclusions stay unchanged.
45. **D-3 Import: wait for the owner's review.** No Hugging Face records are imported and no dry-run results are written into catalogue tables. After the owner approves a final scope, import exactly that scope and report counts, identity outcomes, conflicts, integrity and idempotency.
46. **D-4 Revised roadmap approved** as the working roadmap (`ROADMAP_REVISED.md`).
    - Phase 1 stays the priority: finish it and its final review.
    - **Phase 2 does not start without explicit approval.**
    - All paid activity needs separate explicit budget approval.
    - Keep the three pillars and the extensibility for additional official sources and inference providers.
    - Phase 1 boundaries are unchanged; no premature Phase 2 features.
47. **Execution limits for this round:** no Hugging Face import, no Phase 2, no paid calls or purchases, **no push to GitHub**, no scope expansion without asking.

## Approved by the product owner: round 7 (2026-12-01)
48. **D-2 final Hugging Face import scope:**
    - **Threshold:** ≥ 5,000 downloads in the last 30 days.
    - **Exceptions, regardless of downloads:**
      1. all repositories explicitly linked by OpenRouter (`hugging_face_id`)
      2. all eligible repositories from `aisingapore` and `SeaLLMs`
    - The exceptions are **additive**. A repository qualifying through several rules is counted and imported **once**.
    - Allow-list, pipeline tags and derivative exclusions are otherwise unchanged.
49. **D-3: import NOT authorized yet.** First, a final selection report plus a per-repository import preview file for owner review. Then explicit approval before any import.
50. **Creator aliases:** keep the 12 unverified pairs **unmapped** (only `deepseek-ai`→deepseek and `perplexity-ai`→perplexity are mapped, #43).
51. **Cross-source model identity, confirmed Option A:**
    - auto-match only with strong evidence
    - uncertain or conflicting matches go to manual review
    - source IDs and provenance are preserved
    - **creator identities are never merged just because model identities match**
    - P-12 rules are not broadened without presenting the change for approval
52. **GitHub:** push only after Phase 1 is fully closed.
53. **Limits for this round:** decision documentation, read-only verification and the import preview only. No Hugging Face import, no database writes, no code or schema changes, no Phase 2, no push, no paid calls.

## Owner direction (2026-12-01): continuous growth and delegated decisions
54. **Never a static catalogue.** The platform must **continuously discover, update and expand itself**. No fixed number of models, providers, endpoints, creators or sources may be built in. Selection is by rules that are re-applied on every run, never by fixed lists. Consequences:
    - scheduled synchronization (replaces manual-only P-8)
    - automatic discovery of new creators/organizations (replaces the fixed 28-creator allow-list as the only path)
    - new official sources added through the adapter design
    - growth and freshness made visible
55. **Delegated decision-making.** Claude reviews its own work and **makes technical and product-scope decisions itself**, consistent with the approved vision and decisions. It must not change scope back and forth, and records each decision with its reason here so the owner can overrule it. **The owner still decides:** money (paid calls, plans, purchases), credentials/accounts, legal/terms and anything public, actions outside the project (GitHub push, installs, admin changes), and changes to the product vision (three pillars, users, long-term goal).

## Decided by Claude under #55 (2026-12-01): finishing the Hugging Face import (owner said "go")
56. **Automatic creator discovery.** The 28 configured creators are a *seed*, not a limit. On every run, every Hugging Face creator that an OpenRouter model links to (`hugging_face_id`) is listed too, with the same pipeline tags and the same selection rule. Setting: `app.sources.huggingface.discover-linked-creators` (default true). *Reason:* #54. New creators appear automatically when OpenRouter adds their models, with no code or config change. *Effect on the first run:* 33 creators discovered, 57 extra repos selected (all by the ≥5,000-downloads rule).
57. **G1–G4 implemented; one job instead of two.**
    - **G1:** the D-2 selection (#48) is now a rule in code. A repo is kept when **any** of these holds:
      - ≥ `min-downloads` (5,000, last 30 days)
      - OpenRouter links it
      - its creator is in `always-include-organizations` (aisingapore, SeaLLMs)
      - **it was imported before**
    - **The "imported before" rule is new.** *Reason:* without it, a repo whose downloads dip below 5,000 would drop out and come back, which breaks idempotency and the "not seen" status.
    - **G2 + G3:** every OpenRouter-named repo that the listings did not return is fetched by id, whatever its creator or tag. A renamed repo answers with its new id; the old name is stored as "also known as".
    - **G4:** OpenRouter-linked quantized/adapter/GGUF repos are **included** (P-11 still excludes all others), with variant type `weights_quantized` when quantized or GGUF. *Reason:* OpenRouter explicitly names them as the model's weights. Several are the creator's official release (e.g. DeepSeek-V3.1 in FP8).
    - **Job merge:** the separate `linked-repos` job was removed; `huggingface:models` does everything, so the two jobs can no longer disagree (the cause of G2).
    - **Dropped:** the download-threshold comparison report (`report-download-thresholds`), which D-2 has settled.
58. **Hugging Face import (D-3) executed** after the real dry run reproduced the approved preview exactly (761/761 rows, same identity outcome for each). Report: `docs/reports/2026-12-01_hf_import.md`.
59. **Clear marker for conflict models.** A repo named by several OpenRouter models gets a separate model with the `~hf` slug suffix (as other identity conflicts already do), not a bare number (`…-25072` reads like a version). Migration V9 renamed the one model created by the old rule (`mistralai/voxtral-small-24b-2507~hf`). The conflict itself stays for owner review.

## Owner decisions (2026-12-01, after the Hugging Face import)
60. **Voxtral merged** (owner: "merge").
    - The Hugging Face repo `mistralai/Voxtral-Small-24B-2507` now belongs to the main OpenRouter model `mistralai/voxtral-small-24b-2507`. This was done through the admin API, so it is logged in `model_merge_log`, and the old `~hf` slug redirects.
    - The `-stt` model (OpenRouter's separate speech-to-text listing) stays its own model; that suggestion was recorded as "rejected / keep separate".
    - Follow-up syncs: the first made 1 change (the main model's openness became open weights), the second 0.
61. **UI direction: clean and easy to use, "like explore".** The web app (Phase 2+) is an explore-style experience:
    - a search box first
    - simple filters
    - a clear list or cards of models with the key facts (creator, price, context, open weights, license)
    - one click to the details, and side-by-side comparison
    - little clutter, and plain words instead of jargon
    - works on a phone
    The Phase 2 plan shows mock-ups of the main screens for approval before any UI code. The platform's own design, not a copy of another site.
    *Also:* the owner pushed (approved) the Phase 1 commits to GitHub (#52).

## Decisions Claude must not make silently
- Authentication provider and deployment model.
- Whether user accounts are required in the first MVP.
- Secret storage/encryption approach.
- Whether Hugging Face metadata is stored in bulk or fetched on demand.
- Which Artificial Analysis/public benchmark data may be reused.
- Whether to use LiteLLM or custom provider adapters.
- Background job technology.
- Dataset file formats and upload limits.
- Public/community sharing rules.
- Hosting/deployment target.

## Open questions for product owner
1. ~~Is the first release personal-use only or public multi-user?~~ Personal use (P-1).
2. ~~Should sign-in be included in Phase 1?~~ No (P-7).
3. ~~Manual or scheduled sync?~~ Manual (P-8).
4. Which deployment environment will host the first public version? *Open (not needed until Phase 6).*
5. ~~Should OpenRouter be the only paid inference integration?~~ Yes, using the owner's key (P-2).
6. ~~Maximum development spend?~~ $0 for Phase 1; ask before any spend.
7. Which Khmer task category should be the first benchmark? *Open (Phase 5).*
8. Should user prompts/responses be stored by default, or only when the user saves a run? *Open (Phase 3).*

## Still proposed: awaiting owner approval
- **P-4 First external benchmark source.** LiveBench, after its license is verified (Phase 2+).
- **P-5 First evaluation framework.** Inspect AI for Phase 4. Ragas for the RAG module, lm-eval for vLLM. DeepEval is not used initially.
- **P-9 Background jobs.** A PostgreSQL-backed job table (no Redis or broker) when Phase 4 needs it. Phase 1 uses an in-process background executor.
- P-11, P-12 and P-13 are approved: see items 29–31.
- **P-14: approved (item 40).** Original proposal: time-of-day price tiers (proposed 2026-12-01, from the first real sync). Migration V8 adds a nullable `endpoint_prices.tier_conditions` JSONB column (original `utc_start`/`utc_end`/`utc_days` values, uninterpreted) and includes it in the one-current-price rule. 31 such tiers currently stay only in the raw records. See `docs/reports/2026-12-01_openrouter_first_sync.md` §6.
