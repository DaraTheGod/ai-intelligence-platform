# Hugging Face dry run: results for owner review (2026-12-01)

**Status:** ⏸ Slice 8 review stop. **Nothing was imported.** Hugging Face records, variants and identifiers in the database: **0**.
**Calls:** anonymous, free GET requests only: 56 list requests and 66 repo requests, all successful. The linked-repos dry run was repeated once (another 66) after the rename fix.
**Approval needed:** decisions D-1, D-2 and D-3 below. The import stays locked (`import-approved=false`) until you approve.

## 1. Totals

| | Allow-list job ("models") | Linked-repos job |
|---|---|---|
| Repos listed / named | 2,888 listed under the approved 28 creators × 2 pipeline tags | 200 named by OpenRouter models: 134 already covered by the allow-list job, **66 fetched** |
| Excluded derivatives (quantized/adapter/GGUF, P-11) | 604 | 5 |
| Not accessible anonymously | – | 2 (HTTP 401: `inference-net/schematron-v2-*`) |
| **Would import** | **2,284** | **59** |
| Identity preview: join an existing OpenRouter model by **explicit reference** | **97** | **59** |
| Identity preview: join by exact name | 0 | 0 |
| Identity preview: **new model** (Hugging Face only) | **2,185** | 0 |
| Identity preview: **conflict → review list** | **2** | 0 |
| Renamed repos (linked through the old name) | – | 2 |

There are no organizations with zero matching repos: all 28 allow-listed names exist.

## 2. Per creator

| Creator | Listed | Would import | Excluded | Joins an OpenRouter model | New | Licenses (count) |
|---|---|---|---|---|---|---|
| google | 359 | 337 | 22 | 6 | 331 | gemma 306, apache-2.0 16, other 12, unknown 3 |
| nvidia | 351 | 280 | 71 | 5 | 275 | other 186, cc-by-nc-4.0 24, apache-2.0 19, mit 8, cc-by-4.0 9, unknown 9, llama2 7, llama3.1 6, cc-by-nc-sa-4.0 6, openmdw-1.1 4, llama3 2 |
| allenai | 270 | 266 | 4 | 0 | 266 | apache-2.0 177, unknown 59, odc-by 12, llama3.1 11, other 4, llama3 3 |
| Qwen | 398 | 227 | 171 | 25 | 202 | apache-2.0 143, other 70, unknown 14 |
| microsoft | 195 | 188 | 7 | 1 | 187 | mit 166, apache-2.0 11, other 5, unknown 5, llama3.1 1 |
| ibm-granite | 157 | 121 | 36 | 1 | 120 | apache-2.0 121 |
| inclusionAI | 123 | 107 | 16 | 4 | 103 | mit 57, apache-2.0 42, unknown 8 |
| internlm | 98 | 85 | 13 | 0 | 85 | apache-2.0 48, other 29, unknown 6, mit 2 |
| zai-org | 91 | 85 | 6 | 12 | 73 | mit 37, other 24, unknown 13, apache-2.0 10, llama3.1 1 |
| deepseek-ai | 80 | 77 | 3 | 12 | 65 | other 35, mit 26, unknown 15, apache-2.0 1 |
| tencent | 102 | 70 | 32 | 4 | 66 | other 29, apache-2.0 29, unknown 11, mit 1 |
| LiquidAI | 195 | 63 | 132 | 2 | 61 | other 63 |
| meta-llama | 62 | 60 | 2 | 5 | 53 (+2 conflicts) | llama2 25, llama3.2 15, llama3.1 9, other 5, llama3 5, llama3.3 1 |
| tiiuae | 82 | 57 | 25 | 0 | 57 | other 45, apache-2.0 6, unknown 6 |
| aisingapore | 78 | 46 | 32 | 0 | 46 | mit 25, llama3.1 9, unknown 4, other 3, gemma 2, llama3 2, cc-by-nc-sa-4.0 1 |
| baidu | 39 | 39 | 0 | 1 | 38 | apache-2.0 31, mit 4, other 4 |
| CohereLabs | 33 | 29 | 4 | 4 | 25 | cc-by-nc-4.0 26, apache-2.0 3 |
| 01-ai | 27 | 27 | 0 | 0 | 27 | apache-2.0 27 |
| stepfun-ai | 23 | 20 | 3 | 1 | 19 | apache-2.0 18, mit 2 |
| HuggingFaceTB | 38 | 19 | 19 | 0 | 19 | apache-2.0 17, unknown 2 |
| apple | 18 | 18 | 0 | 0 | 18 | apple-amlr 16, apache-2.0 2 |
| moonshotai | 17 | 17 | 0 | 6 | 11 | other 9, mit 8 |
| MiniMaxAI | 18 | 16 | 2 | 4 | 12 | other 7, apache-2.0 4, mit 3, unknown 2 |
| ai21labs | 11 | 10 | 1 | 0 | 10 | apache-2.0 6, other 4 |
| SeaLLMs | 10 | 10 | 0 | 0 | 10 | other 10 |
| openai | 5 | 5 | 0 | 3 | 2 | apache-2.0 5 |
| mistralai | 7 | 4 | 3 | 1 | 3 | apache-2.0 3, other 1 |
| xai-org | 1 | 1 | 0 | 0 | 1 | apache-2.0 1 |

How to read the licenses:
- They are the creators' own statements (`cardData.license` or a `license:` tag).
- "other" means a custom license; its name and link are stored when given.
- "unknown" means none was stated. It is kept as unknown, never guessed.

## 3. Repos joining existing OpenRouter models (97 + 59)

All 156 come from OpenRouter's **explicit** `hugging_face_id`. Examples:
- Qwen3-14B, Qwen3-32B, Qwen3-Coder-480B
- DeepSeek-V3/V3.2/V4-Pro/V4-Flash, DeepSeek-R1-0528
- gemma-3/4, phi-4, gpt-oss-20b/120b
- GLM-4.5…5.3, Kimi-K2.5…K3.1, MiniMax-M2.5…M3
- Llama-3.3-70B, Llama-4-Maverick/Scout
- LFM3-1.7B

The full list is in the stored dry-run report (`sync_runs.dry_run_report`).

**Renamed repos (handled):** OpenRouter still names the old ids; Hugging Face answers under new ones. Both names now link to one repo:
- `CohereForAI/c4ai-command-a-03-2025` → `CohereLabs/c4ai-command-a-03-2025`
- `cognitivecomputations/Dolphin-Mistral-24B-Venice-Edition` → `dphn/Dolphin-Mistral-24B-Venice-Edition`

## 4. Conflicts that will go to your review list (never merged automatically)

- `meta-llama/Llama-3.1-8B-Instruct`
- `meta-llama/Llama-3.1-70B-Instruct`

In both cases the exact name matches an OpenRouter model, but **OpenRouter's `hugging_face_id` for that model names a different repo**, so P-12 keeps them separate and creates a candidate for you. This is likely an older repo name on OpenRouter's side, but that is not verified. You decide in the review list after the import.

## 5. D-1: Creator name pairs (P-12 rule 5). Your decision for each

The same company can use different names on the two sites. **Explicitly linked models are joined either way.** An alias only decides whether the creator's *other* Hugging Face repos count as the same organization, which affects grouping and duplicate suggestions.

| # | OpenRouter | Hugging Face | Linked models | My assessment |
|---|---|---|---|---|
| 1 | deepseek | deepseek-ai | 14 | Same company (naming pattern) |
| 2 | z-ai | zai-org | 12 | Same company |
| 3 | minimax | MiniMaxAI | 5 | Same company |
| 4 | cohere | CohereLabs | 4 | Same company (Cohere's research lab account) |
| 5 | cohere | CohereForAI | 1 | Same company (CohereLabs' former name, see the rename above) |
| 6 | perplexity | perplexity-ai | 4 | Same company |
| 7 | xiaomi | XiaomiMiMo | 3 | Same company (MiMo model team account) |
| 8 | liquid | LiquidAI | 2 | Same company |
| 9 | stepfun | stepfun-ai | 2 | Same company |
| 10 | bytedance | ByteDance-Seed | 1 | Same company (Seed team account) |
| 11 | antdigital | antdigital-ai | 1 | Same company |
| 12 | recursive | RecursiveSI | 1 | **Uncertain**: please check |
| 13 | meta | meta-models | 2 | **Uncertain**: the main Meta account on Hugging Face is `meta-llama`; please check who `meta-models` is |
| 14 | baseten | baselabs | 5 | **Uncertain**: different names; may be a different organization |

The assessments for 1–11 are based on name patterns only and are **not verified**.
**My recommendation:** approve 1–11, decide 12–14 after a quick look on huggingface.co, or leave them unmapped. Unmapped is safe: those models stay joined through their explicit links.

## 6. D-2: How many Hugging Face-only models to import

The approved policy (P-11) would add **2,185 Hugging Face-only models** to today's 601. Many are official research checkpoints and older or minor releases (e.g. allenai 266, nvidia 275, google 331, mostly Gemma variants).

| Option | Effect |
|---|---|
| **A. Import all, as approved** (2,284 + 59) | Maximum coverage of the 28 creators; many low-interest checkpoints |
| **B. Add a popularity floor** (e.g. ≥ N downloads) | Fewer, more relevant models. Needs a small change to the selection policy (downloads would be read for filtering only, not stored), then a **new dry run** to show counts at a few thresholds before you choose N |
| **C. Linked only for now** (156 repos joining OpenRouter models) | Enriches existing models (license, parameters, openness) with **no** new models; widen later |

**My recommendation: B.** It best fits the project rule "prefer reliable, useful data over a large catalogue". **C** is the safest immediate step. Since B changes the approved selection policy, I will not do it without your approval.

## 7. D-3: Approve the import

After D-1 and D-2, the import runs **once** with `import-approved=true`. That is about 60–150 anonymous requests, plus up to a few hundred for the chosen scope, all free.

Afterwards I will report:
- totals
- identity outcomes
- new review candidates (including the 2 conflicts above)
- integrity checks
- a second run to prove nothing changes
