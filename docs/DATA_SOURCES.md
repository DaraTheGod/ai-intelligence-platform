# Data Sources, Integrations, and Licensing

## 1. Core rule

A public webpage or API response is not automatically permission to store, redistribute, or commercially reuse its data. Before implementing a source, verify current official documentation, terms, rate limits, attribution requirements, and commercial-use/redistribution restrictions.

Record the verification date and link in `docs/SOURCE_REVIEW_LOG.md`.

## 2. Initial sources

### OpenRouter
Intended use:
- Initial inference provider.
- Model catalogue and model metadata.
- Provider/endpoint information where available.
- Pricing and modality information where supplied.
Implementation checklist:
- Verify current official API documentation and response schema.
- Confirm pagination and update behavior.
- Confirm API key handling and rate limits.
- Confirm whether provider/endpoint data can be stored and displayed.
- Record source timestamps and preserve raw source IDs.
- Do not assume every model entry has complete metadata.
Potential endpoints previously identified for verification:
- `GET /api/v1/models`
- `GET /api/v1/providers`
- Model endpoint detail route, if currently documented.
Do not rely on these paths without checking the current official docs.

### Hugging Face Hub
Intended use:
- Model repository metadata, model cards, configuration, tags, license fields, and selected dataset metadata.
Implementation checklist:
- Verify current Hub API/client documentation.
- Respect authentication, rate limits, model-card terms, and repository licenses.
- Treat metadata as creator-provided unless independently verified.
- Store repository ID and retrieval timestamp.
- Avoid downloading large model weights for catalogue synchronization.

### Artificial Analysis
Intended use:
- Potential external benchmark, price, or performance data integration.
Important:
- API availability, access tier, commercial use, attribution, caching, and redistribution rights must be verified directly.
- Do not scrape or copy restricted datasets.
- Do not make this integration a blocker for the MVP.
- If rights are unclear, link to the source and store only independently collected information that is permitted.

### Public benchmark projects
Potential candidates:
- LiveBench.
- EleutherAI LM Evaluation Harness task definitions/results.
- Hugging Face datasets and leaderboards.
- LMArena public information, subject to its current data terms.
- Other benchmark maintainers' published datasets/results.
For every benchmark, document:
- benchmark owner
- official source
- dataset license
- task and metric definitions
- version/date
- model version/endpoint mapping
- whether results are imported, independently reproduced, or user-submitted

## 3. Reuse evaluation frameworks

Potential tools:
- Ragas — RAG evaluation.
- DeepEval — LLM test cases and evaluation.
- EleutherAI LM Evaluation Harness — standardized language-model evaluations.
- Inspect AI — task/agent evaluation.
These are candidate integrations, not mandatory dependencies. Check license, version, maintenance, supported models, and fit before choosing.

## 4. Inference integrations

### Initial
- OpenRouter.

### Later
- Ollama.
- vLLM.
- Direct provider APIs where there is a strong user need.

Do not add LiteLLM automatically. Evaluate it when multiple provider protocols and local endpoints make a shared adapter worthwhile. The platform may implement a small internal provider interface first.

## 5. Local telemetry
Potential sources:
- Ollama API and runtime metadata.
- vLLM metrics endpoint.
- NVIDIA DCGM or supported GPU monitoring interfaces.
Check platform compatibility and permissions. If telemetry cannot be collected, mark it unavailable rather than estimating.

## 6. Source registry fields

Each source should have:
- source_id
- display_name
- source_type
- official_docs_url
- terms_url
- license_or_terms_summary
- commercial_reuse_status: unknown / permitted / restricted / prohibited / review_required
- attribution_requirement
- last_reviewed_at
- reviewed_by
- notes

## 7. Provenance requirements

For imported records/fields, capture where feasible:
- source_id
- external_id
- source_url
- retrieved_at
- source_updated_at
- raw_payload_hash
- normalization_version
- field-level source mapping
- confidence/verification status

Never use a single generic "source" label when fields come from different sources.
