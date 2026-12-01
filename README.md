# AI Intelligence, Development & Research Platform

A detailed product and engineering specification for building an integrated platform inspired by AI model intelligence sites, with additional tools for model development, practical evaluation, local AI, RAG, and Khmer-language research.

**Status:** Product specification / implementation blueprint  
**Implementation status:** Not yet implemented  
**Working name:** AI Intelligence, Development & Research Platform

> This repository is a planning package for Claude Code. It is not a claim that all integrations, benchmark data, or licensing permissions have already been verified.

## 1. What we are building

One platform with three connected pillars:

1. **AI Intelligence** — discover and compare models, providers, endpoints, capabilities, pricing, and benchmark results.
2. **AI Development** — use models through a practical gateway and playground, manage providers, compare prompts, and track usage.
3. **AI Research** — run reproducible experiments, evaluate RAG applications and agents, benchmark local deployments, and build Khmer/multilingual evaluations.

The goal is not to clone another website page-for-page. The platform should combine public AI ecosystem intelligence with hands-on development and research workflows.

## 2. Read these documents in order

1. `CLAUDE.md` — instructions for Claude Code.
2. `docs/PROJECT.md` — product vision, users, scope, and success criteria.
3. `docs/FEATURES.md` — feature catalogue and acceptance criteria.
4. `docs/ARCHITECTURE.md` — proposed system architecture and boundaries.
5. `docs/DATA_SOURCES.md` — external sources, APIs, provenance, and licensing checks.
6. `docs/DATABASE_DESIGN.md` — conceptual data model.
7. `docs/API_DESIGN.md` — proposed API surface.
8. `docs/SECURITY.md` — security and privacy requirements.
9. `docs/ROADMAP.md` — implementation phases and gates.
10. `docs/TESTING_AND_QUALITY.md` — test strategy and data-quality requirements.
11. `docs/DECISIONS.md` — decisions already made and questions requiring approval.
12. `prompts/` — ready-to-use prompts for Claude Code.

## 3. Recommended first milestone

Build only the **Data Foundation**:

- Repository and application skeleton.
- PostgreSQL schema and migrations.
- OpenRouter model/provider data ingestion, subject to current official API documentation.
- Hugging Face metadata ingestion for selected fields, subject to current API documentation and terms.
- Normalized model, provider, and endpoint records.
- Provenance and synchronization logs.
- Basic backend endpoints and a simple catalog screen.
- Automated tests and a repeatable local development environment.

Do not start every navigation item at once.

## 4. Suggested technology

- Frontend: Next.js + React + TypeScript.
- Main backend: Java + Spring Boot.
- Evaluation / ML integration service: Python + FastAPI.
- Database: PostgreSQL.
- Local development: native services on the developer machine (PostgreSQL 18, JDK 21, Node, Python venv). **No Docker** (owner decision 2026-12-01, `docs/DECISIONS.md` #27).
- Charts: Recharts or another maintained React chart library.
- Version control: Git.

Start as a modular monolith. The Python evaluation service can be a separately deployable component when it is actually needed. Do not introduce Kubernetes, Kafka, Redis, or a large microservice architecture without a demonstrated requirement.

## 5. How to use with Claude Code

From the project root:

```bash
claude
```

Start with `prompts/00_planning_only.md`. Ask Claude to inspect the specification, verify current external documentation and licensing, identify gaps, and create a proposed implementation plan. **Do not authorize code implementation until you review and approve that plan.**

Then use one phase prompt at a time from `prompts/`.

## 5a. Run the backend locally (Phase 1, no Docker)

Requirements: JDK 21, your local PostgreSQL 18. Maven is downloaded automatically by `mvnw`.

One-time setup (see `scripts/db/README.md`):
1. `.\scripts\start-postgres.ps1 start`
2. `psql -U postgres -h localhost -f scripts\db\create-local-databases.sql` (creates role + `aiplatform` + `aiplatform_test`)
3. `Copy-Item .env.example .env`, then fill in `DB_PASSWORD` and `ADMIN_PASSWORD` (never commit `.env`)

Each session:
```powershell
.\scripts\start-postgres.ps1 start
cd backend
.\mvnw.cmd test               # unit tests (no database needed)
.\mvnw.cmd verify             # unit + integration tests (uses aiplatform_test; tests may wipe it)
.\mvnw.cmd spring-boot:run    # start the API on http://127.0.0.1:8080
```
- Health: http://127.0.0.1:8080/actuator/health
- API explorer (Swagger UI): http://127.0.0.1:8080/swagger-ui.html
- Admin routes (`/api/v1/admin/**`) require `ADMIN_USERNAME` / `ADMIN_PASSWORD` from `.env`.

### Run catalogue syncs from the command line
Until the admin API exists (Phase 1 slice 10), syncs are started with the command-line runner. It runs the listed jobs in order, prints progress and problems, then exits. From `backend/`, after `.\mvnw.cmd package`:
```powershell
# Dry run: count what would change, write nothing (1 free request for models; 0 for endpoints)
java -jar target\platform-backend-0.0.1-SNAPSHOT.jar --spring.main.web-application-type=none `
  --app.sync.cli-jobs=openrouter:providers,openrouter:models,openrouter:endpoints --app.sync.cli-dry-run=true

# Real run: anonymous, free GET requests only. Endpoints take ~1 request/second (~12 minutes the first time).
java -jar target\platform-backend-0.0.1-SNAPSHOT.jar --spring.main.web-application-type=none `
  --app.sync.cli-jobs=openrouter:providers,openrouter:models,openrouter:endpoints
```
- Add `--app.sync.cli-force=true` to refetch endpoint lists that are still fresh (less than 24 h old).
- Order matters: `providers` → `models` → `endpoints`.
- Hugging Face job: `huggingface:models`. Lists the seed creators, fetches every repo OpenRouter names, discovers their creators, then imports the repos that pass the selection rule (DECISIONS #56-57). Run it after `openrouter:models`. A real import also needs `--app.sources.huggingface.import-approved=true`; use `--app.sync.cli-dry-run=true` first to see what it would select.

### Use the API
With the app running (`.\mvnw.cmd spring-boot:run` or `java -jar target\platform-backend-0.0.1-SNAPSHOT.jar`):
- Browse everything in Swagger UI: http://127.0.0.1:8080/swagger-ui.html
- Examples:
  - `GET /api/v1/models?q=qwen&outputModality=text&sort=context`
  - `GET /api/v1/models/{id}/endpoints` (exact prices as text)
  - `GET /api/v1/models/{id}/provenance`
- Admin (login from `.env`): start/cancel syncs, watch runs, decide identity candidates. See `docs/API_DESIGN.md`.
- Artificial Analysis is refused by design (link-only, P-3).

## 6. Important rules

- Never invent model specifications, prices, benchmark scores, provider availability, or performance results.
- Keep external benchmark results separate from this platform's own results and community-submitted results.
- A model, provider, and model-provider endpoint are different entities.
- Store source, retrieval time, version, methodology, and licensing notes for imported data.
- Do not scrape or redistribute third-party data unless permitted by the source's current terms.
- Never expose provider API keys in browser code or logs.
- Do not run paid benchmark workloads or incur paid API usage without explicit approval.
- Keep the first version small, testable, and useful.
