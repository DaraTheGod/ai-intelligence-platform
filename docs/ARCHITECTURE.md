# System Architecture

> **Phase 1 as built (2026-12-01):**
> - One Spring Boot 4.1 / Java 21 application with modules `common`, `config`, `sources` (sync engine), `catalogue` (data + read API), `identity` (P-12 rules, candidates, merges) and `integrations` (OpenRouter, Hugging Face).
> - Native PostgreSQL 18; Flyway V1–V9 (V9 = data correction only); no Docker.
> - Jobs run in a bounded background pool, or via the command-line runner.
> - The Python evaluation service and the Next.js frontend are not built yet (Phases 2–4 of `ROADMAP_REVISED.md`).

## 1. Architectural approach

Begin with a **modular monolith** for the main application, plus a Python evaluation service when evaluation libraries justify a separate runtime.

Do not begin with microservices, Kubernetes, Kafka, or Redis. Add infrastructure only when measured requirements justify it.

## 2. Logical components

### Frontend — Next.js
Responsibilities:
- Navigation, pages, forms, charts, tables.
- Authentication UI.
- Model catalogue and detail views.
- Playground and experiment interfaces.
- Calls only the application backend; never call provider APIs using secret keys from the browser.

### Main backend — Spring Boot
Suggested modules:
- identity / user workspace
- catalogue
- providers and endpoints
- data sources and synchronization
- benchmark metadata/results
- gateway and inference orchestration
- usage and cost
- experiments and datasets
- reporting / exports

Responsibilities:
- Authentication and authorization.
- Domain validation and business rules.
- Persistence and transactions.
- External source adapters for metadata APIs.
- Provider inference requests or gateway coordination.
- Audit records and usage tracking.

### Evaluation service — Python / FastAPI
Responsibilities:
- Execute evaluation jobs.
- Integrate Ragas, DeepEval, LM Evaluation Harness, Inspect AI where appropriate.
- Compute supported metrics.
- Normalize evaluation outputs into a documented schema.
- Run controlled benchmark workloads.
Not responsible for owning the main user/account database schema.

### Database — PostgreSQL
Stores normalized catalogue, source provenance, users, API key references/secret vault references, prompts, runs, datasets, experiments, and results.

### External systems
- OpenRouter: initial model inference and model/provider metadata.
- Hugging Face Hub: selected model/dataset metadata.
- Ollama: local inference endpoint.
- vLLM: local/self-hosted inference endpoint.
- Optional evaluation sources: only after access and terms review.

## 3. High-level data flow

### Catalogue sync
Scheduler/manual admin action → source adapter → raw source snapshot → validation/normalization → model/provider/endpoint upsert → sync report.

Keep source snapshots or selected raw payloads for debugging and provenance, subject to storage and licensing rules.

### Inference
Browser → Spring Boot → authorization and key resolution → provider adapter → provider API → normalized response → usage/run persistence → browser.

### Evaluation
Browser → Spring Boot creates experiment → Python evaluation worker/service → approved model/application endpoints → metrics/results → Spring Boot persists or coordinates result storage → browser.

## 4. Important domain distinctions

- **Model:** the model identity/family or published model.
- **Provider:** organization/service that hosts or serves a model.
- **Endpoint:** a particular model served by a provider, with its own ID, pricing, limits, and capabilities.
- **Benchmark:** named evaluation specification/dataset/methodology.
- **Benchmark result:** a score for a specific model/version/endpoint on a benchmark at a specific time.
- **Experiment:** a user-defined evaluation configuration.
- **Experiment run:** one execution of that configuration.
- **Dataset:** a versioned collection of test cases.
- **Inference run:** a single request/response execution.

Do not collapse these into one table.

## 5. Suggested repository layout

```text
/
├── CLAUDE.md
├── README.md
├── docs/
├── prompts/
├── frontend/
│   ├── app/
│   ├── components/
│   ├── features/
│   └── lib/
├── backend/
│   ├── src/main/java/
│   ├── src/main/resources/db/migration/
│   └── src/test/java/
├── evaluation-service/
│   ├── app/
│   ├── evaluators/
│   └── tests/
├── infra/
│   └── docker/
├── scripts/
└── .env.example
```

Claude may propose a better layout, but must explain why before changing it.

## 6. Technology guidance

- Frontend: Next.js, TypeScript, Tailwind CSS; choose a component library after checking current maintenance and compatibility.
- Backend: Java Spring Boot, Spring Security, validation, JPA or JDBC as appropriate.
- Database: PostgreSQL with Flyway or Liquibase.
- Evaluation: Python FastAPI and pinned dependency versions.
- Local development: native PostgreSQL 18, Spring Boot, Next.js and FastAPI (Python venv) on the developer machine. No Docker (`DECISIONS.md` #27). Docker may be offered later as an option only.
- Charts: Recharts or a maintained alternative.
- API documentation: OpenAPI.
- Tests: JUnit, integration tests, frontend tests, pytest.

## 7. Reliability and scaling

- Idempotent sync jobs.
- Bounded retries with exponential backoff and jitter.
- Explicit provider timeouts.
- Rate-limit handling.
- Pagination and cursor support.
- Partial failure reporting.
- Background jobs only when long-running operations require them.
- Store run status: queued, running, succeeded, partially_succeeded, failed, cancelled.
- Make cancellation and retry semantics explicit.

## 8. Configuration

Environment variables for:
- database connection
- application authentication secrets
- encryption key or external secret manager reference
- OpenRouter API key
- Hugging Face token if needed
- local endpoint URLs
- evaluation service URL
- allowed origins and runtime profiles

Commit `.env.example` with placeholders only. Never commit `.env`.
