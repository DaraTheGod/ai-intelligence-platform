# Implementation Log

Claude Code should update this file after every approved implementation task.

## Status
- Phase: 0 — Product and technical validation
- Implementation: Not started
- Last updated: Initial specification package

## Completed
- Initial product concept and scope documented.
- Initial architecture and technology direction documented.
- Initial conceptual database model documented.
- Initial roadmap and quality requirements documented.

## Current blockers
- External API documentation and terms still need verification.
- Open product decisions in `DECISIONS.md` need owner approval.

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

## Current blockers (updated)
- Owner decisions P-1 to P-10 and the open questions above.
- The Artificial Analysis Data Platform Terms PDF could not be machine-read. It needs a manual read, but it does not block the MVP.
- ~~A Java JDK is needed before Phase 1.~~ Resolved 2026-12-01.

## Next action
The owner reviews `docs/PHASE_1_PLAN.md` and answers questions A–D. Do not start Phase 1 until it is approved.
