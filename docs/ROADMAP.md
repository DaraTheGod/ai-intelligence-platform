# Development Roadmap

> **Superseded as the working roadmap on 2026-12-01 by [`ROADMAP_REVISED.md`](ROADMAP_REVISED.md) (DECISIONS #46).** Kept for history.


## Phase 0 — Product and technical validation
Deliverables:
- Review this specification.
- Verify official API documentation, schemas, limits, and terms.
- Confirm first-release user journeys.
- Finalize architecture, database schema, and repository structure.
- Record decisions and open questions.

Exit criteria:
- User approves plan.
- No unresolved blocker around initial source access.
- Data reuse rules are documented.
- Phase 1 scope is frozen.

## Phase 1 — Data Foundation (P0)
Build:
- Monorepo or agreed repository layout.
- Docker Compose for local development.
- PostgreSQL and migrations.
- Spring Boot application skeleton.
- Source registry and sync-run records.
- OpenRouter catalogue adapter.
- Selected Hugging Face metadata adapter if approved.
- Normalized models/providers/endpoints.
- Idempotent sync and error reporting.
- Basic tests and README setup instructions.

Acceptance:
- A developer can start the app locally from documented instructions.
- Sync can be run repeatedly without duplicate records.
- Source and retrieval time are stored.
- Partial API failures are reported.
- Unknown fields remain null.
- Tests cover normalization and duplicate handling.

## Phase 2 — AI Intelligence MVP
Build:
- Model list/search/filter.
- Provider list/detail.
- Model detail with endpoints and provenance.
- Basic compare view.
- Price display only when source data is valid and timestamped.
- External benchmark display only for approved sources.

Acceptance:
- UI clearly shows source and freshness.
- Filters work with pagination.
- No fabricated values.
- Model, provider, and endpoint relationships are correct.

## Phase 3 — AI Development
Build:
- OpenRouter gateway adapter.
- Secure key handling.
- Model playground.
- Request history.
- Usage/cost tracking.
- Saved prompts.
- Side-by-side comparison.

Acceptance:
- Keys never reach frontend.
- Provider errors are safely normalized.
- Request config and endpoint are recorded.
- Cost is labelled estimated or provider-reported.
- Paid calls require explicit user action.

## Phase 4 — Experiment Studio
Build:
- Dataset and version management.
- Test-case import/export.
- Experiment configurations.
- Evaluation service integration.
- Run queue/status and per-case results.
- Compare experiment runs.

Acceptance:
- Reruns record exact dataset/config/version.
- Partial failures are visible.
- Metrics have definitions.
- User data is isolated.

## Phase 5 — Specialized evaluation
Build in separate increments:
1. RAG Evaluation.
2. Local AI Lab (Ollama).
3. Local AI Lab (vLLM).
4. GPU telemetry where supported.
5. Agent evaluation.
6. Khmer benchmark dataset and scoring.

Acceptance:
- Each module has a documented methodology and test set.
- Hardware/runtime context is captured for local benchmarks.
- Khmer dataset governance and quality checks exist before public ranking.

## Phase 6 — Research Hub and public release
Build:
- Public/private dataset visibility.
- Research reports.
- Experiment sharing.
- Moderation and takedown.
- Public API and usage limits if justified.

Acceptance:
- Public sharing is opt-in.
- Licenses and attribution are visible.
- Private content and credentials cannot leak.
- Abuse and cost controls are in place.

## Rule
Complete and review one phase before starting the next. A later phase may be re-prioritized only through an explicit decision.
