# Feature Catalogue and Acceptance Criteria

Priority labels:
- **P0:** required for foundation/MVP.
- **P1:** important after MVP.
- **P2:** later/advanced.

## A. Overview (P1)
Purpose: summarize catalogue coverage and the user's activity.
- Counts of models/providers/endpoints, with clear "last synchronized" timestamp.
- Recently updated models, recent runs, usage/cost summary.
- Data-source health and sync failures for administrators.
Acceptance: all figures are derived from stored records; no invented totals.

## B. Models (P0)
- Search by model name/creator.
- Filters: modality, provider availability, open/proprietary status, context range, supported capabilities, source.
- Sort by name, recently updated, verified price fields, or measured results when available.
- Model detail: creator, description, release date, model family, modalities, context, input/output formats, license, parameter count only if sourced, endpoints, pricing, benchmark records, sources.
Acceptance:
- A model can exist independently of any provider endpoint.
- Missing metadata is shown as unknown/not supplied.
- Every imported field can be traced to a source and sync time.
- Search/filter behavior is tested.

## C. Providers (P0)
- Provider directory.
- Provider details and supported endpoints.
- Provider status/availability only when supplied by a reliable current source.
- Provider-specific endpoint metadata and pricing.
Acceptance: provider and model records are not conflated.

## D. Endpoints (P0)
An endpoint represents a particular model served by a particular provider, with provider-specific configuration.
- Model, provider, external endpoint ID.
- Pricing and limits where provided.
- Supported parameters/modalities where documented.
- Availability/health timestamps where observed.
Acceptance: one model can have many endpoints; endpoint identity is stable and source-attributed.

## E. Benchmarks (P1)
- Benchmark catalogue and methodology page.
- External benchmark result import only where access and reuse are permitted.
- Display source, date, model/version, endpoint, sample size if known, and methodology.
- Separate external results from this platform's runs and community submissions.
Acceptance: never combine incompatible benchmark versions into one ranking without a documented normalization method.

## F. Media Models (P2)
- Image, video, speech, audio, and music model categories.
- Capability and cost metadata where available.
- Modality-specific playgrounds only after policy, provider, and safety requirements are defined.
Acceptance: no modality is displayed as supported unless confirmed by source/provider metadata.

## G. Model Recommender (P1)
- User chooses task, budget, latency preference, modalities, context needs, and deployment preference.
- Recommend only from available verified data.
- Explain why each option is recommended and identify missing evidence.
Acceptance: recommender output is transparent and does not imply a universal objective ranking.

## H. Data Playground / Analytics (P2)
- User-selected datasets/metrics and chart creation.
- Export user-owned results.
- Clear source labels and units.
Acceptance: charts do not silently mix incompatible units or evaluation versions.

## I. AI Gateway (P1)
- Unified backend interface to approved providers.
- Initial provider: OpenRouter.
- Later: direct providers, Ollama, vLLM.
- Server-side key management.
- Request validation, timeout, retry policy, usage capture, request status.
- Optional provider/model routing and fallback only after behavior is tested.
Acceptance:
- Keys never reach the browser.
- Provider errors are normalized without hiding useful diagnostics.
- Paid calls require user action and visible cost context where possible.
- Usage fields are nullable when not supplied by provider.

## J. Model Playground (P0/P1)
- Prompt editor with system/user messages.
- Model and endpoint selection.
- Supported parameters (temperature, max output tokens, top-p, etc. only if endpoint supports them).
- Streaming where supported.
- Side-by-side comparison.
- Latency, token usage, estimated cost.
- Save prompt and run.
Acceptance: record exact model/endpoint and parameters for each run; label estimated vs provider-reported cost.

## K. Experiment Studio (P1)
- Dataset and test-case management.
- Experiment configuration.
- Batch run orchestration.
- Evaluator/rubric selection.
- Per-case results and aggregate metrics.
- Rerun and compare.
Acceptance: experiment records are reproducible and partial failures are retained.

## L. RAG Evaluation (P1/P2)
- RAG project and dataset.
- Ingest/import retrieval traces or call a supported application API.
- Retrieval metrics: precision@k, recall@k, MRR/nDCG where ground truth supports them.
- Answer metrics: faithfulness, relevance, correctness where suitable.
- Citation evaluation: citation presence, source match, claim support.
- Compare chunk size/overlap, embeddings, rerankers, and generation settings.
Acceptance: metrics are described with limitations; LLM-judged scores are labelled as model-judged and not ground truth.

## M. Local AI Lab (P1/P2)
- Register local endpoint.
- Initial targets: Ollama and vLLM.
- Run controlled prompt workloads.
- Measure latency, throughput, concurrency, error rate, and memory/GPU telemetry if available.
- Record hardware, driver, CUDA/runtime, quantization, batch and context settings.
Acceptance: compare only runs with enough configuration metadata; do not infer GPU usage if telemetry is unavailable.

## N. Khmer Benchmark (P2)
Potential task categories:
- Reading comprehension.
- Translation Khmer ↔ English.
- Summarization.
- Grammar and spelling.
- Instruction following.
- Reasoning and mathematics.
- Question answering with source passages.
- Speech recognition and text-to-speech in a later speech-specific module.
Requirements:
- Document dialect/register, script, source, licensing, annotation instructions, and quality review.
- Use at least two annotators for high-impact test sets where feasible.
- Avoid leakage between public development data and hidden evaluation data.
- Report human agreement and known limitations.
Acceptance: no public ranking until dataset, scoring, and review procedures are documented.

## O. Research Hub (P2)
- Publish experiment summaries, datasets, methodology, and reproducibility details.
- Private by default; public sharing is explicit.
- Moderation, licensing, versioning, and takedown workflow.
Acceptance: public content cannot expose secrets, private prompts, or private dataset records.

## P. My Workspace (P0/P1)
- Saved prompts.
- Recent runs.
- Saved comparisons.
- Datasets and experiments.
- API key configuration.
- User settings and data export/delete controls.
Acceptance: user-owned data is isolated by authenticated user ID.
