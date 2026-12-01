# External Source Review Log

Use this table to record source verification. Do not mark a source approved until the current official documentation and terms have been checked.

Review status of this log: **Phase 0 desk review, 2026-12-01.** Pages were read through automated fetches and searches, so a few long pages were only partly readable. Those are marked below. **No source is approved yet.** Approval is the product owner's decision.

| Source | Official docs reviewed | API/schema verified | Terms/licensing reviewed | Commercial reuse | Last reviewed | Decision / notes |
|---|---|---|---|---|---|---|
| OpenRouter (catalogue API) | Yes | Partly (from docs; no live call made) | Partly (ToS §1–11 verbatim, §12+ summarized) | **Unclear**: storing and redisplaying catalogue data is not expressly authorized | 2026-12-01 | Fine for a private prototype through the documented API. Ask OpenRouter before any public display. |
| OpenRouter (inference) | Yes | Partly | Partly | Allowed inside your own product. **"Reselling API access" and "developing a competing service" are prohibited.** | 2026-12-01 | Prefer bring-your-own-key (BYOK) per user. See DECISIONS P-2. |
| OpenRouter Data API (rankings/analytics) | Yes (secondary) | No | Docs state CC BY 4.0 | Permitted with attribution (as stated in docs; verify page) | 2026-12-01 | Separate from the models catalogue. Optional later. |
| Hugging Face Hub | Yes | Partly | Partly (ToS effective 2022-09-15) | Per-repo: metadata and model cards are creator-provided under the repo's own license | 2026-12-01 | Fetch selected fields only. Always send HF_TOKEN. |
| Artificial Analysis | Yes | No (no key) | Partly (**Data Platform Terms PDF unreadable; needs a manual read**) | **Free tier: internal use only, no redistribution.** Commercial package needed for redistribution. | 2026-12-01 | Do **not** integrate for public display. Link out only. |
| LiveBench | Partly | No | Partly (LICENSE fetch failed) | README states leaderboard results are CC BY 4.0 and code is Apache-2.0 | 2026-12-01 | Promising first external benchmark source. Verify LICENSE and HF dataset cards. |
| LMArena | Partly (secondary) | No | Partly | Preference datasets: prompts are CC BY 4.0, model outputs follow provider terms. Leaderboard dataset license **unverified**. | 2026-12-01 | Do not import yet. |
| Ragas | Yes | N/A | Yes: Apache-2.0 | Permitted (Apache-2.0) | 2026-12-01 | v0.4.4 (2026-11-14). **Telemetry on by default.** Set `RAGAS_DO_NOT_TRACK=true`. Repo appears moved to `vibrantlabsai/ragas`. Candidate for the RAG module. |
| DeepEval | Yes | N/A | Yes: Apache-2.0 | Permitted (Apache-2.0) | 2026-12-01 | v4.3.6 (2026-11-25). **PostHog telemetry on by default.** Set `DEEPEVAL_TELEMETRY_OPT_OUT=1`. It auto-loads `.env`; set `DEEPEVAL_DISABLE_DOTENV=1`. Tied to the Confident AI cloud. Not recommended first. |
| LM Evaluation Harness | Yes | N/A | Yes: MIT | Permitted (MIT) | 2026-12-01 | v0.4.13. Chat endpoints support **generation tasks only**. Loglikelihood and multiple-choice tasks (e.g. MMLU) need a completions endpoint with logprobs. Best fit is Local AI Lab (vLLM). |
| Inspect AI | Yes | N/A | Yes: MIT | Permitted (MIT) | 2026-12-01 | v0.3.292 (2026-11-23). Native OpenRouter provider (`openrouter/...`, `OPENROUTER_API_KEY`). Recommended first evaluation framework. |

## Detailed notes

### OpenRouter (reviewed 2026-12-01)
- Terms: https://openrouter.ai/terms ("Last Updated: August 31, 2026")
  - §7 prohibits using automated means "to scrape or copy any information on the Site or the Services".
  - §7 prohibits accessing the Service "for purposes of reselling API access to Models or otherwise developing a competing service".
  - §5.1 allows incorporating the Service into "your own products and services" for "your customers". §5.2 requires flowing the Terms down to them.
  - §3.2 makes the account holder responsible for all activity and charges under their keys.
  - §12 treats OpenRouter-provided data as "Materials", usable only as expressly authorized. This clause was read as a summary only.
- Models: `GET https://openrouter.ai/api/v1/models` — https://openrouter.ai/docs/api/api-reference/models/list-all-models-and-their-properties
  - Pagination: `offset`, `limit` (default 500, max 1000). The full list is returned when both are omitted.
  - **Only text-output models are returned by default.** Use `output_modalities=all` for every modality.
  - Prices are **USD per token, as strings** (e.g. `"0.00003"`), not per million.
  - Fields include `id`, `canonical_slug`, `name`, `created`, `description`, `context_length`, `architecture{modality,input_modalities,output_modalities,tokenizer,instruct_type}`, `pricing{prompt,completion,image,request,input_cache_read,...}`, `supported_parameters`, `per_request_limits`, `top_provider{context_length,max_completion_tokens,is_moderated}`, `expiration_date`, `knowledge_cutoff`, and `hugging_face_id`. `hugging_face_id` was seen in a summary, not verbatim.
  - Responses can include Artificial Analysis index data. That is third-party data: do not redisplay it.
- Endpoints per model: `GET /api/v1/models/{author}/{slug}/endpoints`
  - Fields: `provider_name`, `tag`, `context_length`, `max_completion_tokens`, `pricing`, `quantization`, `status` (integer enum; meaning undocumented), uptime over 5m/30m/1d, and latency and throughput percentiles.
  - Latency and throughput are null unless the request is authenticated.
- Providers: `GET /api/v1/providers` returns `name`, `slug`, `privacy_policy_url`, `terms_of_service_url`, `status_page_url`, `headquarters`, and `datacenters`. It has no pricing.
- Limits: https://openrouter.ai/docs/api_reference/limits
  - Free variants: 20 requests/min, plus 50/day (or 1000/day after $10 of credits). Failed requests count.
  - A 429 carries the `X-RateLimit-*` headers.
  - Extra keys do not raise limits.
  - `GET /api/v1/key` reports usage and limits for a key.
- Cost: chat `usage` includes `cost` (unit not stated on the page). `GET /api/v1/generation?id=gen-...` returns `total_cost` in USD, `latency`, and the provider.
- Per-user keys: `POST /api/v1/keys` takes a management key and supports a USD `limit` and `limit_reset`.

### Hugging Face Hub (reviewed 2026-12-01)
- Rate limits (https://huggingface.co/docs/hub/en/rate-limits) use 5-minute fixed windows. Hub API limits are 500 per window anonymous (per IP), 2,500 for PRO, and 6,000 for Enterprise. Free-account figures may change.
- A 429 carries the `RateLimit` headers. Always send `HF_TOKEN`.
- ToS: https://huggingface.co/terms-of-service. Content stays owned by its uploader, and license notices must not be removed. Treat metadata as creator-provided.

### OpenRouter details observed in real anonymous responses (2026-12-01; used by slices 4–5)
- `links.details` is OpenRouter's own endpoint-list address. It uses the dated `canonical_slug`, and **plain and offering ids share it** (`liquid/lfm-3-1.7b` and `liquid/lfm-3-1.7b:free` both → `/api/v1/models/liquid/lfm-3-1.7b-20261106/endpoints`). Each address is fetched once.
- Aliases (`~…`) carry `alias_target` as an object `{name, slug}`.
- Each endpoint entry states its own `model_id`, `provider_name`, `tag` (e.g. `<provider>/<quantization>`), `quantization`, `pricing`, limits, `status` (an integer with undocumented meaning, stored raw), and live `uptime_*`, `latency_*` and `throughput_*` figures. **The live figures are not stored in Phase 1.**
- Pricing keys seen in model objects: prompt, completion, image, audio, input_audio_cache, web_search, internal_reasoning, input_cache_read, input_cache_write, input_cache_write_1h, image_token, image_output, audio_output, request, overrides (tiers by `min_prompt_tokens`). Endpoint entries add `discount` (a number).
- **`pricing.overrides` has two kinds of tiers (first real sync):** 166 by `min_prompt_tokens`, and 31 by time of day (`utc_start`, `utc_end`, sometimes `utc_days`; e.g. `{"utc_start":0,"utc_end":1400,...}`). The meaning of the values (e.g. HHMM) is not documented in what was reviewed. Proposal P-14.
- Endpoint lists can be empty (all 9 routers and some media/preview models), and an endpoint can state a `model_id` different from the list it appears in.
- **Units:** only prompt and completion (USD per token) and request (per request) are documented. All other components are stored with unit `unknown`.

### Hugging Face list API (verified by anonymous GET, 2026-12-01)
- `GET https://huggingface.co/api/models?author=…&pipeline_tag=…&sort=downloads&direction=-1&limit=…&expand[]=cardData&expand[]=safetensors&expand[]=tags&…` works.
- Pagination: a cursor in the `Link: <…&cursor=…>; rel="next"` response header.
- Rate-limit headers:
  - `RateLimit-Policy: "fixed window";"api";q=500;w=300`
  - `RateLimit: "api";r=<remaining>;t=<seconds to reset>`
- Lineage: tags `base_model:<repo>`, `base_model:finetune:<repo>`, `base_model:quantized:<repo>`. `cardData.base_model` holds a string or a list.
- License: in `cardData.license` and tag `license:*`. The top-level `license` may be null.
- Parameter count: `safetensors.total`.
- Policy: do not copy README/model-card text; link to it and attribute the author.

### Artificial Analysis (reviewed 2026-12-01)
- Sources: https://artificialanalysis.ai/data-api, /data-api/docs, /api-reference, and /terms-of-use (last revised 2026-09-15).
- Tiers:
  - Free: $0, 100 requests per 24h, "Internal use only; no redistribution."
  - Pro: $417/month per seat, 500 requests per 24h, "Restricted external use" (undefined).
  - Commercial: quoted price, "Commercial redistribution with attribution".
- Attribution is required on all tiers.
- Site Terms §2.2(c): no access "in order to build a similar or competitive website, product, or service". §3.3 prohibits scraping.
- **Unread:** the Data Platform Terms PDF. A human must read it before any decision.

### Evaluation frameworks (reviewed 2026-12-01)
Licenses, versions and dates come from the PyPI and GitHub pages listed in the table above.
