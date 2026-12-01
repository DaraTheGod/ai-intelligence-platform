# First real OpenRouter sync: verification report (2026-12-01)

**Scope:** Phase 1 slice 5 review stop. Anonymous, free catalogue GET requests only.
**Database:** local dev database `aiplatform`.
**Owner decision pending:** time-of-day price tiers (§6).

## 1. Runs

| Run | Mode | Result | Processed | New | Changed | Unchanged | Failed | Skipped | Duration |
|---|---|---|---|---|---|---|---|---|---|
| providers | dry run | succeeded | 124 | 124 | 0 | 0 | 0 | 0 | 0:01 |
| models | dry run | succeeded | 734 | 734 | 0 | 0 | 0 | 0 | 0:00 |
| endpoints | dry run | succeeded | 0 (nothing stored yet) | – | – | – | – | – | 0:00 |
| providers | **real** | succeeded | 124 | 124 | 0 | 0 | 0 | 0 | 0:01 |
| models | **real** | succeeded | 734 | 733 | 0 | 0 | 0 | 1 | 0:07 |
| endpoints | **real** | succeeded | 601 | 601 | 0 | 0 | 0 | 0 | 11:04 |
| providers | rerun | succeeded | 124 | 0 | 0 | **124** | 0 | 0 | – |
| models | rerun | succeeded | 734 | 0 | **1** (real upstream change) | 732 | 0 | 1 | – |
| endpoints | rerun | succeeded | 601 | 0 | 0 | **601** (fresh, 0 requests) | 0 | 0 | – |

## 2. Totals stored

| Providers | Organizations | Models | Variants | Endpoints | Price rows | External IDs | Raw records | Claims | Modality rows |
|---|---|---|---|---|---|---|---|---|---|
| 124 | 88 | 601 | 601 | 1,536 | 7,528 | 3,206 | 1,458 | 6,542 | 1,846 |

- Models: 592 `model` + 9 `router`, all listed.
- 734 OpenRouter entries = 587 models + 119 `:free`/`:batch` offerings + 28 aliases. Offering-only models were created once; 27 aliases were linked.
- Output modalities:
  - text: 351
  - other: 124 (raw words: decisions, rerank, speech, transcription)
  - image: 71
  - embeddings: 40
  - video: 30
  - audio: 4
- Prices by unit:
  - `per_token`: 3,398 (326 tiered)
  - `unknown`: 4,122 (293 tiered)
  - `per_request`: 8
  - all in USD
- Provider matching: **1,536 / 1,536 endpoints** linked to a provider; 0 unmatched.

## 3. Integrity checks (all 0 = pass)

| Check | Result |
|---|---|
| Benchmarks / Artificial Analysis in raw records | 0 |
| Artificial Analysis in claims | 0 |
| Live uptime/latency/throughput stored | 0 |
| Duplicate current prices | 0 |
| Missing amount on a non-variable price | 0 |
| Stored amount ≠ original text | 0 |
| Model names with "(free)/(batch)" suffix | 0 |
| Dangling model identifiers | 0 |
| Field conflicts | 0 |
| Artificial Analysis sync enabled | 0 |

**Idempotency:** the rerun stored nothing new. The single "changed" model is real: between the two runs OpenRouter added `logprobs` to `z-ai/glm-5`'s supported parameters. The old value is kept as history (`superseded_at`).

## 4. Notes and warnings

- 1 skipped: alias `~unbiased/pareto-latest` points to `unbiased/pareto-26.10`, which OpenRouter does not list. No model was invented.
- 34 `PRICE_NOT_STORED` notes, all the same cause: **time-of-day price tiers** (see §6).
- 32 models have no endpoints:
  - 31: OpenRouter returned an **empty** endpoint list (the 9 routers; some video/image/speech/embedding models; preview entries; `openai/o4-mini`, which is listed only as `:batch`)
  - 1 (`google/gemini-2.5-pro-preview`): its list's endpoints state a different `model_id`, so they were linked to the model they name (by design)

## 5. Samples (owner can compare on openrouter.ai)

| Model | Name stored | Context | Endpoints | Cheapest prompt / completion (USD per token) |
|---|---|---|---|---|
| `deepseek/deepseek-v4-pro` | DeepSeek: DeepSeek V4 Pro 0423 | 1,048,576 | 12 | 0.000000888188 / 0.0000015082 |
| `google/gemini-4-hydrogen` | Google: Gemini 4 Hydrogen | 1,048,576 | 5 | 0.00000075 / 0.00000375 |
| `liquid/lfm-3-1.7b` | LiquidAI: LFM3-1.7B | 262,144 | 1 | 0.00000008 / 0.0000002 |
| `openai/o4-mini` | OpenAI: o4 Mini | 200,000 | 0 (empty list upstream) | – |

Per-provider detail for `deepseek/deepseek-v4-pro` (12 endpoints: Alibaba ×2, Azure, Baidu, DeepInfra ×3, Novita, Relace, SiliconFlow, StreamLake, Venice) was checked. Every price is stored exactly as received.

**Automated comparison:** the rerun re-downloaded the live list and compared all 734 entries with the stored data. 732 were identical and 1 had a genuine upstream change.

## 5a. No paid calls

- `OPENROUTER_API_KEY` in `.env`: empty. `HF_TOKEN`: empty.
- No OpenRouter key is referenced anywhere in the application code.
- The integration clients only use HTTP GET, on `/providers`, `/models?output_modalities=all` and each model's `links.details` endpoints address.
- Anonymous requests cannot be billed: there is no account or key attached.

## 6. Finding that needs an owner decision: time-of-day price tiers

The real data contains **two kinds** of `pricing.overrides` tiers:

- 166 tiers by input size (`min_prompt_tokens`). **Stored.**
- 31 tiers by **time of day** (`utc_start`, `utc_end`, sometimes `utc_days`), e.g. off-peak prices on Alibaba/DeepSeek endpoints. **Not stored as price rows**, because `endpoint_prices` has no column for a time window. They are fully preserved in the raw records, and each endpoint's base price is stored.

Proposed fix (needs approval because it changes the approved schema): migration **V8**.
- Add a nullable `tier_conditions` JSONB column to `endpoint_prices`, holding the original condition fields, e.g. `{"utc_start":1400,"utc_end":0}`.
- Include it in the "one current price" uniqueness rule.
- The condition values are stored exactly as given; their meaning (for example whether `1400` means 14:00 UTC) is **not interpreted** until documented.
