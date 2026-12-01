# Data dictionary (implemented schema, migrations V1–V9; V9 changes data only, no schema)

The source of truth is `backend/src/main/resources/db/migration/` (every line is commented). For a guided tour, see `SCHEMA_WALKTHROUGH.md`. `DATABASE_DESIGN.md` is the original concept.

Conventions:
- UUID keys
- `TIMESTAMPTZ` in UTC
- controlled vocabularies are `TEXT` + `CHECK`
- unknown = `NULL`
- **rows are never deleted by syncs** (`listing_status = 'not_seen'` instead)

| Table | One row = | Key rules |
|---|---|---|
| `sources` | an external source and what we may do with it | `reuse_status`; `sync_enabled` cannot be true for link-only sources (Artificial Analysis) |
| `sync_runs` | one execution of a job | one queued/running run per (source, job); progress and counts; `dry_run_report` |
| `sync_run_items` | one problem/note of a run | failed / skipped / warning with a safe message |
| `organizations` | a company or group (creator and/or provider) | lowercase `slug`; name null if not stated |
| `providers` | a service that runs models | from OpenRouter `/providers`; `provider_type` |
| `models` | one trained model (base and instruct are separate, DECISIONS #36) | our own lowercase `slug`; `model_kind` (model/router); observed `openness_status`; `merged_into_model_id` redirect |
| `model_variants` | a concrete form of a model | `api_listing` (`openrouter:<id>`), `weights_original` (`huggingface:<repo>`); license and parameters always with their origin |
| `model_lineage` | "child is a finetune/merge/… of parent" | no self-links; evidence recorded |
| `model_modalities` | one input/output modality of a model | controlled vocabulary + original word + where it came from |
| `external_ids` | an identifier a source uses for one of our rows | exactly one target; unique per (source, type, lowercased id); `match_method` (source_native / explicit_reference / exact_slug / owner_confirmed) |
| `source_records` | the latest sanitized raw payload of an item | SHA-256 fingerprint; **DB refuses `benchmarks`/`artificial_analysis` content**; live figures and download counters are stripped before storage |
| `field_claims` | one sourced fact (value + JSON path + time) | one current claim per (subject, field, source, path); history via `superseded_at`; view `field_conflicts_v` |
| `identity_match_candidates` | "maybe the same model" for the owner | ordered unique pair; decisions remembered |
| `model_merge_log` | an owner-confirmed merge | survivor, merged model, counts moved |
| `endpoints` | a model at a provider via an access source | unique (access source, external model id, tag); `status_raw` kept uninterpreted |
| `endpoint_prices` | one exact price of an endpoint | NUMERIC amount + raw text + unit (documented only, else `unknown`); `is_variable`; size tier `tier_min_prompt_tokens`; time conditions `tier_conditions` (V8, uninterpreted); history via `valid_to`; one current price per (endpoint, component, size tier, conditions) |
