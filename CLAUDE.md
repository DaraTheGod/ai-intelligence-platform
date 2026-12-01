# Claude Code Project Instructions

## Role
Act as a senior product-minded software architect and implementation engineer. Help build the AI Intelligence, Development & Research Platform described in `docs/`.

## Before changing code
1. Read the relevant specification documents.
2. Inspect the existing repository and identify what already exists.
3. State assumptions and important uncertainties.
4. For architectural or scope-changing work, propose a plan and wait for approval.
5. Do not silently change the agreed technology stack or product scope.

## Product principles
- Three pillars: AI Intelligence, AI Development, AI Research.
- Differentiate through integrated workflows: unified model access, practical playground, RAG evaluation, local AI benchmarking, and Khmer/multilingual evaluation.
- Do not claim a feature is unique without checking the current capabilities of relevant competitors.
- Prefer reliable, reproducible data over a large but untrustworthy catalogue.

## Engineering rules
- Prefer a modular monolith initially.
- Keep frontend, Spring Boot backend, and Python evaluation service boundaries explicit.
- Use PostgreSQL migrations; never rely on undocumented manual database changes.
- Use typed request/response models and validation.
- Add tests for business logic, data ingestion, API behavior, and failure cases.
- Handle pagination, retries, rate limits, timeouts, and partial source failures.
- Make synchronization idempotent.
- Do not hardcode secrets. Use environment variables and documented local examples.
- Never put provider API keys in frontend code, browser storage, source control, or logs.
- Avoid unnecessary dependencies and infrastructure.
- Keep documentation in sync with implementation.

## Data integrity rules
- Do not fabricate model names, metadata, pricing, context windows, benchmark scores, or performance metrics.
- Record source/provider, external identifier, retrieval time, source URL where available, and relevant license/terms notes.
- Distinguish model creator, model, provider, and endpoint.
- Preserve original source values when normalizing them.
- Keep unknown values null/unknown, not guessed.
- Keep external, platform-generated, and community-submitted benchmark results separate.
- Never use third-party data for commercial redistribution until its terms have been reviewed and approved.

## Cost and external services
- Do not make paid API calls, purchase plans, rent GPUs, or run costly benchmark suites without explicit user approval.
- Prefer mock fixtures and small test samples during development.
- Use OpenRouter as the initial inference integration unless an approved decision changes this.
- Treat Artificial Analysis API/data access and reuse as unconfirmed until current terms and access are verified.

## Workflow
- Work incrementally, one approved phase at a time.
- Before implementation, provide: scope, file plan, data flow, risks, and acceptance criteria.
- After implementation, run relevant tests and report exact commands/results.
- Do not claim tests passed if they were not run.
- Do not begin the next phase automatically.
- Keep a `docs/IMPLEMENTATION_LOG.md` with completed work, decisions, blockers, and next steps.
