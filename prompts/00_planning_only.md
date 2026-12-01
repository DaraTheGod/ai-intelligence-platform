# Prompt 00 — Analyze and Plan Only (No Code)

You are the senior software architect for this project.

Read:
- `CLAUDE.md`
- `README.md`
- every file in `docs/`

The goal is to build the AI Intelligence, Development & Research Platform described in these documents.

## Strict instruction
**Do not write application code, generate the application skeleton, install dependencies, or modify implementation files yet.** You may create or improve planning documentation only.

## Tasks
1. Summarize the product in your own words and identify any contradictions.
2. Review the three product pillars and feature priorities.
3. Verify the current official documentation for proposed external APIs and tools. Prioritize OpenRouter and Hugging Face. Use official sources for API behavior.
4. For each external source, identify available fields, authentication, pagination, rate limits, caching, terms, attribution, and commercial redistribution restrictions. If a fact cannot be verified, mark it unknown.
5. Specifically investigate whether Artificial Analysis data/API can be accessed and reused under the intended use. Do not assume it can.
6. Review whether Ragas, DeepEval, LM Evaluation Harness, and Inspect AI are appropriate; do not add all of them automatically.
7. Review the model/provider/endpoint data model. Identify missing entities, constraints, and normalization problems.
8. Review security, API-key storage, user isolation, cost controls, and SSRF risks.
9. Propose a repository structure and responsibilities for frontend, Spring Boot backend, and Python evaluation service.
10. Propose a detailed Phase 1 implementation plan with milestones, files to create, tests, and acceptance criteria.
11. Identify scope risks, uncertain assumptions, and decisions that require my approval.
12. Update planning docs where useful, especially `DECISIONS.md`, `SOURCE_REVIEW_LOG.md`, `ARCHITECTURE.md`, `DATABASE_DESIGN.md`, and `ROADMAP.md`.
13. Add source links and review dates for facts you verify.

## Output required
Return:
- Product understanding.
- Recommended architecture.
- Proposed database refinements.
- Verified integration matrix.
- Licensing/data-use risk table.
- Phase 1 task breakdown.
- Test and acceptance plan.
- Open questions requiring my decision.
- Explicit list of files changed.

Stop after planning. Wait for my approval before coding.
