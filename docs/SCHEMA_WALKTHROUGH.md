# Schema walkthrough (slice 2 review)

About 20 minutes. You only **look**; nothing here changes data.

## 0. Open the database

```powershell
.\scripts\start-postgres.ps1 status          # should say "server is running"
psql -U aiplatform_app -h localhost -d aiplatform
```
psql asks for the `aiplatform_app` password (the `DB_PASSWORD` in your `.env`). Type it at the prompt; it won't be shown.

Useful psql commands: `\dt` lists tables, `\d tablename` describes one table, `\q` quits.

## 1. The big picture: 16 tables in 5 groups

```sql
\dt
```

| Group | Tables | One-line purpose |
|---|---|---|
| Sources & sync | `sources`, `sync_runs`, `sync_run_items` | Where data comes from, what we may do with it, and every sync run with its problems |
| Who | `organizations`, `providers` | Who **makes** models vs. who **serves** them |
| What | `models`, `model_variants`, `model_lineage`, `model_modalities` | One row per real model; its concrete forms; how models derive from each other; what goes in and out |
| Where data came from | `external_ids`, `source_records`, `field_claims` (+ view `field_conflicts_v`) | Every source ID, the raw payload fingerprint, and every single fact with its source and time |
| Identity review | `identity_match_candidates`, `model_merge_log` | "Maybe the same model?" for **you** to decide, and a log of merges |
| Serving & price | `endpoints`, `endpoint_prices` | A model at a provider, with exact prices and price history |

## 2. Look at the source registry

```sql
SELECT source_key, source_type, reuse_status, sync_enabled, attribution_text FROM sources;
```
Artificial Analysis is `link_only` and `sync_enabled = f`. **Try to switch it on** (it must fail):
```sql
UPDATE sources SET sync_enabled = true WHERE source_key = 'artificial_analysis';
```
Expected: `ERROR: ... violates check constraint "ck_sources_no_sync_when_not_allowed"`. This is decision P-3, enforced by the database itself.

## 3. How one model is represented

```sql
\d models
\d model_variants
\d external_ids
```

Things to notice:

- `models.slug` is **our own** `namespace/name` in lowercase. No single source owns it.
- One model has many `model_variants`: an OpenRouter listing, the Hugging Face weights repo, and later quantized files. The `variant_key` looks like `huggingface:qwen/qwen3-14b`.
- `external_ids` keeps the source's **original spelling** (`Qwen/Qwen3-14B`) and a lowercased copy for matching. The constraint `ux_external_ids` means the same ID can't create two models just because the letter case differs (decision P-12).
- `license_origin` and `parameter_count_origin` record **where** a value came from. A value without its origin is rejected.
- `release_date` exists but will stay empty unless a source states a real release date.

## 4. Provenance: every fact has a source and a time

```sql
\d field_claims
\d+ field_conflicts_v
```
- Each claim is a single fact, such as "license = apache-2.0", with the source, the place in the payload (`source_path`) and the time.
- When a value changes, the old claim gets `superseded_at`, so history is kept.
- `field_conflicts_v` lists facts that sources disagree on. Both values stay visible.

## 5. Prices are exact and keep history

```sql
\d endpoint_prices
```
- `amount` is `numeric` with no size limit, so it never rounds. `raw_value` keeps the original text.
- `is_variable = true` is used for OpenRouter's `"-1"` ("price varies"). The amount must then be empty.
- `tier_min_prompt_tokens` stores tiered prices, for example a different price above 272,000 input tokens.
- `valid_to` closes an old price when it changes. Only one *current* price is allowed per component and tier.

## 6. Two safety nets against Artificial Analysis data

```sql
\d source_records
```
Look at the two check constraints: `ck_source_records_no_benchmarks` and `ck_source_records_no_artificial_analysis`. Even if application code had a bug, PostgreSQL would refuse to store that data.

## 7. Questions to consider (answer whatever you like)

1. Do the five groups make sense? Is anything confusing?
2. **Model vs. variant:** should base and instruct versions be separate models linked by lineage (current design), or variants of one model?
3. Is it OK that rows are **never deleted**, only marked `not_seen`?
4. Anything you'd like added to the schema before data starts flowing in slice 3?

When you're done: `\q`
