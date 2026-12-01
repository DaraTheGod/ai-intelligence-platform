# Hugging Face import scope (D-2) and creator aliases (D-1): results for owner review

**Date:** 2026-12-01.
**Nothing imported:** Hugging Face records and variants written = 0.
**Calls:** anonymous, free GETs only: 14 organization profiles and 56 list requests. No paid calls. Nothing pushed.

---

## Part A: D-1 creator alias verification (DECISIONS #43)

**Rule used.** A pair is **verified** only if all three hold:
1. Hugging Face marks the organization as **verified** (`isVerified` in its official profile).
2. Its **official full name matches** the creator name OpenRouter itself uses (the prefix of OpenRouter's model names, e.g. "DeepSeek: …").
3. OpenRouter **explicitly links** that creator's models to repos under that Hugging Face account (`hugging_face_id`).

Similar names alone never count.

**Evidence sources:**
- Hugging Face organization profile API, `https://huggingface.co/api/organizations/<name>/overview`; the public page is `https://huggingface.co/<name>`
- OpenRouter model data in our database (model names and `hugging_face_id`), retrieved 2026-12-01

| # | OpenRouter (name used by OpenRouter) | Hugging Face (official full name) | HF verified | Names match | Explicit links | Result |
|---|---|---|---|---|---|---|
| 1 | deepseek ("DeepSeek") | [deepseek-ai](https://huggingface.co/deepseek-ai) ("DeepSeek") | ✅ | ✅ | 14 | **Verified → mapped** |
| 6 | perplexity ("Perplexity") | [perplexity-ai](https://huggingface.co/perplexity-ai) ("Perplexity") | ✅ | ✅ | 4 | **Verified → mapped** |
| 4 | cohere ("Cohere") | [CohereLabs](https://huggingface.co/CohereLabs) ("Cohere Labs") | ✅ | ✗ (research lab sub-brand) | 4 | Not mapped |
| 2 | z-ai ("Z.ai") | [zai-org](https://huggingface.co/zai-org) ("Z.ai") | ✗ | ✅ | 12 | Not mapped (org not verified) |
| 3 | minimax ("MiniMax") | [MiniMaxAI](https://huggingface.co/MiniMaxAI) ("MiniMax") | ✗ | ✅ | 5 | Not mapped (org not verified) |
| 8 | liquid ("LiquidAI") | [LiquidAI](https://huggingface.co/LiquidAI) ("Liquid AI") | ✗ | ✅ (spacing only) | 2 | Not mapped (org not verified) |
| 9 | stepfun ("StepFun") | [stepfun-ai](https://huggingface.co/stepfun-ai) ("StepFun") | ✗ | ✅ | 2 | Not mapped (org not verified) |
| 11 | antdigital ("Ant Digital") | [antdigital-ai](https://huggingface.co/antdigital-ai) ("Ant Digital") | ✗ | ✅ | 1 | Not mapped (org not verified) |
| 5 | cohere ("Cohere") | [CohereForAI](https://huggingface.co/CohereForAI) ("CohereForAI", 0 models: renamed) | ✗ | ✗ | 1 | Not mapped |
| 7 | xiaomi ("Xiaomi") | [XiaomiMiMo](https://huggingface.co/XiaomiMiMo) ("Xiaomi MiMo") | ✗ | ✗ | 3 | Not mapped |
| 10 | bytedance ("ByteDance") | [ByteDance-Seed](https://huggingface.co/ByteDance-Seed) ("ByteDance Seed") | ✗ | ✗ | 1 | Not mapped |
| 12 | recursive ("Recursive") | [RecursiveSI](https://huggingface.co/RecursiveSI) ("Recursive Superintelligence, Inc.") | ✗ | ✗ | 1 | Not mapped (uncertain) |
| 13 | meta ("Meta") | [meta-models](https://huggingface.co/meta-models) ("Meta Inc.") | ✅ | only after dropping "Inc." | 2 | Not mapped (uncertain, see below) |
| 14 | baseten ("Baseten") | [baselabs](https://huggingface.co/baselabs) ("baselabs") | ✗ | ✗ | 5 | Not mapped (uncertain) |

**Applied:** `deepseek-ai → deepseek` and `perplexity-ai → perplexity`, in `application.yml` and tested. **All other pairs stay unmapped.**
- Their explicitly linked models still join correctly.
- Their other Hugging Face repos form their own organization records (e.g. `zai-org`, `liquidai`).

**Optional, needs your call:** pairs 4 and 13 have *verified* Hugging Face organizations, but the names differ ("Cohere Labs" vs "Cohere"; "Meta Inc." vs "Meta"). Pairs 2, 3, 8, 9 and 11 match by official name, but the organizations are not verified on Hugging Face. I left all of them unmapped, as your rule requires. You can approve any of them individually if you consider the evidence sufficient.

---

## Part B: D-2 download-threshold comparison (DECISIONS #44)

**What the threshold measures:** Hugging Face `downloads` = **downloads in the last 30 days** (huggingface_hub `ModelInfo`).
- It is not quality, not API availability and not a benchmark.
- Used only for this report; never stored.
- All 2,284 non-derivative repos had a value (0 unknown).
- The allow-list (28 creators, 2 pipeline tags) and the derivative exclusions are unchanged.

### B1. Totals per threshold

| Threshold (30-day downloads) | Eligible repos | Linked to existing OpenRouter models | New Hugging Face-only models | Conflicts → manual review | Derivatives excluded (at this threshold) |
|---|---|---|---|---|---|
| none (approved policy) | 2,284 | 97 | 2,185 | 2 | 604 |
| **≥ 1,000** | **1,157** | 94 | **1,061** | 2 | 368 |
| **≥ 5,000** | **617** | 94 | **521** | 2 | 219 |
| **≥ 10,000** | **490** | 87 | **401** | 2 | 186 |

The 2 conflicts are the same at every threshold: `meta-llama/Llama-3.1-8B-Instruct` and `-70B-Instruct`.

### B2. Five separate kinds of availability (do not mix them)

| Threshold | (1) Hugging Face repo available | (2) OpenRouter inference available* | (3) Direct-provider API | (4) Local deployment possible: public weights / gated weights** | (5) Independently benchmarked |
|---|---|---|---|---|---|
| none | 2,284 | 96 | not tracked in Phase 1 | 1,860 / 424 | 0 |
| ≥ 1,000 | 1,157 | 93 | not tracked | 1,041 / 116 | 0 |
| ≥ 5,000 | 617 | 93 | not tracked | 539 / 78 | 0 |
| ≥ 10,000 | 490 | 87 | not tracked | 421 / 69 | 0 |

\* Repos joining an OpenRouter model that currently has at least one listed endpoint.
\*\* Weights can be downloaded; **not tested on any hardware**. "Gated" means access needs the creator's approval.

**(5) is 0** because Phase 1 has no benchmark results. Being on Hugging Face or OpenRouter says nothing about quality.

### B3. Retained per creator

| Creator | All | ≥1k | ≥5k | ≥10k |
|---|---|---|---|---|
| google | 337 | 78 | 50 | 39 |
| nvidia | 280 | 158 | 61 | 45 |
| allenai | 266 | 97 | 37 | 25 |
| Qwen | 227 | 173 | 139 | 128 |
| microsoft | 188 | 70 | 33 | 23 |
| ibm-granite | 121 | 76 | 32 | 23 |
| inclusionAI | 107 | 64 | 8 | 3 |
| zai-org | 85 | 45 | 28 | 22 |
| internlm | 85 | 40 | 18 | 12 |
| deepseek-ai | 77 | 64 | 41 | 38 |
| tencent | 70 | 37 | 13 | 9 |
| LiquidAI | 63 | 44 | 27 | 18 |
| meta-llama | 60 | 34 | 27 | 26 |
| tiiuae | 57 | 38 | 15 | 7 |
| **aisingapore** | 46 | **5** | **0** | **0** |
| baidu | 39 | 15 | 9 | 6 |
| CohereLabs | 29 | 13 | 8 | 6 |
| 01-ai | 27 | 21 | 20 | 15 |
| stepfun-ai | 20 | 15 | 6 | 5 |
| HuggingFaceTB | 19 | 17 | 9 | 8 |
| apple | 18 | 4 | 1 | 1 |
| moonshotai | 17 | 17 | 15 | 15 |
| MiniMaxAI | 16 | 13 | 8 | 7 |
| ai21labs | 10 | 5 | 2 | 1 |
| **SeaLLMs** | 10 | **4** | **2** | **0** |
| openai | 5 | 5 | 4 | 4 |
| mistralai | 4 | 4 | 4 | 4 |
| xai-org | 1 | 1 | 0 | 0 |

### B4. Observations for your decision

1. **Southeast Asian creators would almost disappear:** aisingapore 46 → 5 → 0 → 0, and SeaLLMs 10 → 4 → 2 → 0. Popular-download thresholds work against the Khmer/Southeast Asian focus.
2. **A threshold would also drop repos that OpenRouter models explicitly link to** (97 → 87 at ≥10k). Those repos add no new models; they only enrich existing ones (license, parameters, openness).
3. **≥1,000 halves the catalogue growth** (2,185 → 1,061 new models). ≥5,000 and ≥10,000 remove most research checkpoints.

### B5. Options (your decision; nothing happens until you approve)

| Option | New models | Notes |
|---|---|---|
| T1: ≥1,000 | 1,061 | Moderate trim |
| T2: ≥5,000 | 521 | Strong trim |
| T3: ≥10,000 | 401 | Strongest trim |
| **Recommended: T2 + two exceptions** | ~521 + the exceptions | (a) **always** import repos explicitly linked by OpenRouter models (enrichment, not catalogue growth); (b) **always** import the Southeast Asian creators (aisingapore, SeaLLMs) regardless of downloads, because of the Khmer focus |

Both exceptions change the selection rule slightly, so they need your explicit approval. If you choose a plain threshold, the import follows it exactly. Separately, the 59 repos from the linked-repos job are always explicit links (no new models) and can be included unchanged.
