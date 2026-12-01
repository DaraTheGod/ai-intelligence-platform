# Database Design — Conceptual Schema

> **Implemented schema:** see `DATA_DICTIONARY.md` and migrations V1–V8 (Phase 1). This file is the original concept and is kept for history.

This is a starting domain model, not a final SQL migration. Claude should review relationships, constraints, indexes, and naming before implementing.

## 1. Catalogue

### models
- id (UUID, PK)
- canonical_slug (unique)
- display_name
- creator_name (nullable)
- model_family (nullable)
- description (nullable)
- release_date (nullable)
- openness_status (unknown/open_weights/proprietary/other)
- parameter_count (nullable; include unit/source)
- context_window_tokens (nullable)
- input_modalities (JSONB or normalized relation)
- output_modalities (JSONB or normalized relation)
- license_name (nullable)
- lifecycle_status
- created_at, updated_at

### providers
- id (UUID, PK)
- canonical_slug (unique)
- display_name
- website_url
- provider_type (hosted_api/local_runtime/self_hosted/other)
- created_at, updated_at

### endpoints
- id (UUID, PK)
- model_id (FK models)
- provider_id (FK providers)
- external_endpoint_id
- display_name
- endpoint_status (unknown/available/unavailable/deprecated)
- input_price_per_million (nullable)
- output_price_per_million (nullable)
- cached_input_price_per_million (nullable)
- currency
- context_limit_tokens (nullable)
- max_output_tokens (nullable)
- supported_parameters (JSONB)
- supported_modalities (JSONB)
- source_id (FK sources)
- source_retrieved_at
- created_at, updated_at
Unique constraint should use provider + external endpoint ID where stable.

### sources
- id, name, source_type
- official_docs_url, terms_url
- reuse_status
- attribution_requirement
- last_reviewed_at
- notes

### source_records
- id
- source_id
- entity_type
- entity_id
- external_id
- source_url
- retrieved_at
- source_updated_at
- raw_payload_hash
- normalization_version
- field_provenance (JSONB)
- validation_status
- validation_notes

## 2. Benchmarks

### benchmarks
- id
- slug
- name
- owner
- description
- task_domain
- metric_definition
- methodology_url
- dataset_version
- license_status
- benchmark_type (external/internal/community)
- created_at, updated_at

### benchmark_results
- id
- benchmark_id
- model_id
- endpoint_id (nullable)
- model_version (nullable)
- score_value
- score_unit
- score_direction (higher/lower)
- sample_size (nullable)
- evaluated_at
- result_source_type (external/platform/community)
- source_id (nullable)
- methodology_version
- confidence_interval (nullable JSONB)
- notes

## 3. Users and secrets

### users
- id
- auth_subject
- email (if permitted/needed)
- display_name
- created_at, updated_at

### provider_credentials
- id
- user_id
- provider_id
- credential_label
- secret_reference (reference to encrypted secret store; not plaintext)
- last_four_hint (optional)
- created_at, updated_at
- revoked_at

Do not store plaintext API keys in the database. If an encrypted-at-rest implementation is chosen, document key management, rotation, and access controls.

## 4. Playground and usage

### saved_prompts
- id
- user_id
- title
- system_prompt
- message_template (JSONB)
- tags
- created_at, updated_at

### inference_runs
- id
- user_id
- endpoint_id
- prompt_id (nullable)
- request_config (JSONB, redact secrets)
- response_content (subject to retention policy)
- status
- started_at, completed_at
- latency_ms
- time_to_first_token_ms (nullable)
- input_tokens (nullable)
- output_tokens (nullable)
- estimated_cost (nullable)
- provider_reported_cost (nullable)
- error_code (nullable)
- error_summary (nullable)

## 5. Datasets and experiments

### datasets
- id
- owner_user_id (nullable for system dataset)
- name
- description
- license
- visibility (private/unlisted/public)
- current_version_id (nullable)
- created_at, updated_at

### dataset_versions
- id
- dataset_id
- version_label
- schema_version
- created_at
- changelog

### test_cases
- id
- dataset_version_id
- external_case_id
- input_payload (JSONB)
- expected_output (JSONB, nullable)
- reference_context (JSONB, nullable)
- metadata (JSONB)
- split (train/dev/test/hidden/other)

### experiments
- id
- owner_user_id
- name
- description
- experiment_type (model_eval/rag_eval/agent_eval/local_benchmark)
- dataset_version_id
- configuration (JSONB)
- evaluator_version
- visibility
- created_at, updated_at

### experiment_runs
- id
- experiment_id
- status
- started_at, completed_at
- code_version
- runtime_environment (JSONB)
- summary_metrics (JSONB)
- error_summary

### experiment_case_results
- id
- experiment_run_id
- test_case_id
- model_or_endpoint_id
- input_snapshot (JSONB)
- output_snapshot (JSONB)
- metric_values (JSONB)
- judge_details (JSONB)
- latency_ms
- input_tokens, output_tokens
- estimated_cost
- status
- error_summary

## 6. RAG-specific records (later)
Potential entities:
- rag_projects
- rag_connectors
- retrieval_traces
- retrieved_chunks
- rag_evaluation_results

Keep imported trace data minimized and user-controlled. Do not assume the platform can directly inspect arbitrary private RAG systems; provide documented API/trace-import contracts.

## 7. Local benchmark records (later)
Potential entities:
- hardware_profiles
- runtime_profiles
- local_benchmark_runs
- telemetry_samples

Record GPU model, VRAM, driver, CUDA/runtime, operating system, model quantization, context length, batch size, concurrency, and workload details where available.

## 8. Design requirements
- Use UUIDs or another consistent stable key strategy.
- Use foreign keys and appropriate unique constraints.
- Index frequent search/filter columns.
- Use JSONB only for variable source/config payloads; normalize core relationships.
- Add created_at/updated_at and migration history.
- Consider retention and deletion policies for prompts/responses/datasets.
- Never put API secrets in raw request JSON.
