# Prompt 04 — Implement Phase 4: Experiment Studio

Only start after Phase 3 is reviewed and approved.

Implement:
- Dataset creation and versioning.
- Test-case import/export with strict limits and validation.
- Experiment configuration.
- Evaluation service interface.
- One selected evaluation framework only, based on approved fit.
- Experiment run status and cancellation/retry semantics.
- Per-case results and aggregate metrics.
- Reproducibility metadata.

Requirements:
- Do not add all candidate evaluation frameworks by default.
- Never run a large batch without an explicit user confirmation and cost estimate.
- Keep LLM-judged scores labelled as model-judged.
- Record dataset version, model/endpoint, parameters, evaluator version, and run environment.
- Add tests with fixed fixtures.
- Update docs and implementation log.

Do not begin Phase 5.
