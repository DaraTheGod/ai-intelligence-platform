# Final Hugging Face import selection report (D-2 scope): for owner approval

**Date:** 2026-12-01.
**Status (updated):** ✅ G1–G4 implemented and the import done; see `2026-12-01_hf_import.md`. *(At the time of writing, the import was not authorized, DECISIONS #49.)*
**Method: strictly read-only.**
- The database was only read (`SELECT` in a read-only session). Nothing was written; the baseline is still 0 Hugging Face variants or identifiers and 601 models.
- No code or schema was changed.
- Anonymous, free Hugging Face GETs only: 56 list requests + 101 single-repo requests. The analysis was run twice; the second run produced identical numbers.
- A standalone script outside the project applied the **same** rules as the Java code: derivative test, `IdentityResolver`, `CandidateService`. It reproduces the app's earlier dry-run figures exactly:
  - 2,888 listed and 604 derivatives
  - 617 repos at ≥5,000 downloads
  - 97 explicit links (allow-list job) and 59 (linked-repos job)

**Files:**
- **`2026-12-01_hf_import_preview.csv`**: all 761 selected repositories, one row each.
- `2026-12-01_hf_import_preview_not_selected_or_excluded.csv`: every excluded or inaccessible repo, with its reason.

**Scope applied (DECISIONS #48):**
- ≥5,000 downloads in the last 30 days, **plus** exception 1 (every repo OpenRouter explicitly links) and exception 2 (every eligible `aisingapore` / `SeaLLMs` repo).
- Additive, each repo counted once.
- 12 creator aliases left unmapped; only `deepseek-ai`→deepseek and `perplexity-ai`→perplexity are mapped.

---

## 1–7. Counts

| # | Item | Count |
|---|---|---|
| 1 | **Total unique repositories selected** | **761** |
| 2 | **New Hugging Face-only models** | **575** |
| 3 | **Repositories joining existing OpenRouter models** | **185**: all by explicit reference (OpenRouter's `hugging_face_id`); 0 by exact name |
| 4a | Selected via the threshold (≥5,000) | 617 (519 *only* through the threshold) |
| 4b | Selected via exception 1: OpenRouter-linked | 186 (90 *only* through this exception) |
| 4c | Selected via exception 2: aisingapore + SeaLLMs | 56: aisingapore 46, SeaLLMs 10 (54 *only* through this exception) |
| 5 | Overlaps | threshold ∩ linked = **96**; threshold ∩ SEA = **2** (`SeaLLMs/SeaLLM-7B-v2`, `-v2.5`); linked ∩ SEA = **0**; all three = **0**. Check: 617 + 186 + 56 − 96 − 2 − 0 + 0 = **761** ✓ |
| 6 | **Identity conflicts needing manual review** | **1**: `mistralai/Voxtral-Small-24B-2507`, named by **two** OpenRouter models (`mistralai/voxtral-small-24b-2507` and `…-2507-stt`). P-12 links it to neither; you decide. Predicted similar-name suggestions: **0**. |
| 7a | Inaccessible (HTTP 401, anonymous access refused) | 4: `inclusionai/ling-3.2-flash`, `nvidia/nemotron-3.5-asr-streaming-multilingual-0.6b`, `inference-net/schematron-v2-granite-4.0-h-micro`, `inference-net/schematron-v2-llama-3.2-3b` |
| 7b | Excluded derivatives (quantized/adapter/GGUF, P-11) | 612: 604 from the allow-list listing + 8 more OpenRouter-named repos. **10 of the 612 are named by OpenRouter**, see §11 G4 |
| 7c | Invalid repo ids | 0 |
| 7d | Eligible but not selected (below 5,000, not linked, not SEA) | 1,609 |

Other facts:
- 5 selected repos join an OpenRouter model whose endpoint list is currently **empty**.
- 4 selected repos were **renamed** on Hugging Face (see §9/§11).

## 8. The 94 vs 93 discrepancy (≥5,000 threshold, earlier app dry run)

- **94** = repos from the allow-list listing with ≥5,000 downloads that join an OpenRouter model by explicit reference.
- **93** = how many of those 94 join a model that currently has **at least one listed OpenRouter endpoint**.
- **The one difference** is `baidu/ERNIE-5.5-Flash-Preview` (7,295 downloads), which joins OpenRouter model `baidu/ernie-5.5-flash-preview`. OpenRouter returned an **empty endpoint list** for that model in the real sync, so it is in the catalogue but has no listed inference endpoint today.
- The same single model explains **97 vs 96** without a threshold.

Related: of the 97 explicit links, **3** are below 5,000 (`CohereLabs/c4ai-command-r-08-2024` 227, `…-r-plus-08-2024` 53, `…-r7b-12-2024` 979). That is why the earlier report showed 97 → 94. Exception 1 now keeps all three.

## 9. The 97 vs 59 reconciliation: all 200 repos OpenRouter names

OpenRouter has **201** `hugging_face_id` links that name **200** distinct repos; one repo, Voxtral, is named by two models. Every one is accounted for:

| Creator on allow-list? | How Hugging Face returned it | Outcome | Count |
|---|---|---|---|
| yes | allow-list listing | joins its OpenRouter model (**the "97"** of the models job) | 97 |
| yes | allow-list listing, **under a new name** (renamed) | joins its OpenRouter model via the old name (Llama-3.1-8B/70B-Instruct) | 2 |
| yes | allow-list listing | excluded derivative (`deepseek-ai/DeepSeek-V3.1`, `-V3.1-Terminus`) | 2 |
| yes | only via an individual request (pipeline tag outside the 2 approved, or none) | joins its OpenRouter model | 27 |
| yes | only via an individual request | conflict → review (Voxtral) | 1 |
| yes | only via an individual request | excluded derivative (3 × `mistralai/Ministral-3-*-Instruct-2512`) | 3 |
| yes | — | not accessible (401) | 2 |
| no | only via an individual request (**the "59"** of the linked-repos job = 58 here + 1 below) | joins its OpenRouter model | 58 |
| no (`CohereForAI`) | allow-list listing, under its new name `CohereLabs/…` | joins `cohere/command-a` via the old name | 1 |
| no | only via an individual request | excluded derivative (`jaredpalmer/kev-4b`, 2 × `prism-ml/*-gguf`, 2 × `sentence-transformers/all-MiniLM-*`) | 5 |
| no | — | not accessible (401) | 2 |
| | | **Total** | **200** |

**In short:**
- **97** = the allow-list job's straightforward links.
- **59** = the linked-repos job's links for creators *outside* the allow-list. That is 58, plus CohereForAI→CohereLabs, which the linked-repos job resolves through the rename.

They don't overlap, and **97 + 59 = 156**. Exception 1 brings the total of OpenRouter-linked selected repos to **186**:
- 156
- \+ 27 allow-list-creator repos with other pipeline tags
- \+ 2 renamed Llama repos
- \+ 1 Voxtral (review)

## 10. No duplicates

Verified on the preview:
- **761 unique repo ids** (case-insensitive). Repos qualifying several ways appear once.
- The **575 proposed new model identities are unique** and don't collide with existing OpenRouter slugs.
- **No OpenRouter model receives more than one repo** (max = 1).
- The database enforces the same on import: unique `variant_key`, unique `(source, id_type, external_id)`, unique model `slug`. Every repo is stored idempotently (a rerun changes nothing, as tested).

**Condition:** this holds for the import **as specified in this preview**. The current code differs in 3 places (§11); fixing them is what makes the import match this file.

---

## 11. ⚠️ Changes needed before the import can match this preview (presented for approval, NOT made)

The approved scope (#48) is not fully implemented yet, and I made no code changes (#53). With the **current** code, the import would differ from this preview:

| # | Gap | Effect with current code | Proposed change (needs your approval) |
|---|---|---|---|
| **G1** | No threshold/exception filter exists; the models job imports *every* eligible allow-list repo | Would import **2,284 + 59** repos instead of the 761 selected | Add the D-2 selection rule: ≥5,000 **or** OpenRouter-linked **or** creator in {aisingapore, SeaLLMs}, configurable. Downloads used for selection only, never stored. |
| **G2** | The linked-repos job skips OpenRouter-named repos whose creator is on the allow-list, assuming the listing covers them, but the listing only returns the 2 approved pipeline tags | **28 OpenRouter-linked repos would be missed** (27 links + Voxtral review) | Fetch every OpenRouter-named repo that the listing did not return, whatever its creator |
| **G3** | Renamed repos returned by the listing under their **new** name are not connected to OpenRouter's **old** name | `Llama-3.1-8B/70B-Instruct` → **2 false conflicts**; `CohereLabs/c4ai-command-a-03-2025` → **1 duplicate model** next to `cohere/command-a` | Resolve OpenRouter-named old names first (a redirect gives the new id), then apply them as "also known as" in the models job. This uses the **existing** explicit-reference rule; it adds no new matching rule. |
| **G4** *(decision only)* | P-11 excludes quantized/adapter/GGUF repos. 5 OpenRouter-linked repos are excluded this way, including official releases tagged as quantized (`deepseek-ai/DeepSeek-V3.1`, `-V3.1-Terminus`, 3 × Ministral-3 Instruct) | They stay excluded (no change) | Keep excluded (**default**), or allow an exception for explicitly OpenRouter-linked repos. That would change P-11. |

**My recommendation:** approve G1–G3 as one small, tested change. Each would get a regression test reproducing this preview's counts with fixtures. Keep G4 excluded for now. Afterwards I re-run this read-only preview against the updated code and show you that it produces **exactly** these 761 rows before you authorize D-3.

## 12. What happens after your approval
1. You approve G1–G3, and choose G4.
2. I implement and test them, and re-run the read-only preview; it must equal this file.
3. You give D-3 authorization.
4. I run the import once.
5. I report imported counts, identity outcomes, conflicts, integrity checks and a rerun proving idempotency.
6. Phase 1 closes → push to GitHub (#52).
