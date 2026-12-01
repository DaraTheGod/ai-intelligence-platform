# Prompt 01 — Implement Phase 1: Data Foundation

Read `CLAUDE.md` and the relevant planning documents, especially:
- `docs/ARCHITECTURE.md`
- `docs/DATABASE_DESIGN.md`
- `docs/DATA_SOURCES.md`
- `docs/ROADMAP.md`
- `docs/DECISIONS.md`

Implement **Phase 1 only**, using the plan I approved.

## Scope
- Agreed repository structure.
- Local development setup and PostgreSQL.
- Database migrations.
- Spring Boot backend skeleton.
- Source registry and synchronization run records.
- OpenRouter metadata integration, only after official API behavior and terms have been verified.
- Hugging Face selected metadata integration only if approved.
- Model/provider/endpoint normalization and persistence.
- Idempotent synchronization.
- Basic read APIs and automated tests.

## Rules
- Do not implement the full frontend or later phases.
- Do not add Artificial Analysis integration unless explicitly approved and licensing is confirmed.
- Do not add paid inference or run paid benchmarks.
- Do not add Kafka, Kubernetes, Redis, or microservices without approval.
- Use mock fixtures for tests.
- Do not invent fields missing from the source.
- Preserve provenance and retrieval timestamps.
- Keep `.env` out of Git.
- Update docs and `docs/IMPLEMENTATION_LOG.md`.

## Working method
1. First provide a concise implementation plan and expected file changes.
2. Implement one vertical slice at a time.
3. Run tests after each slice.
4. Report exact commands and test results.
5. Stop when Phase 1 acceptance criteria in `docs/ROADMAP.md` are met.
6. Do not begin Phase 2.
