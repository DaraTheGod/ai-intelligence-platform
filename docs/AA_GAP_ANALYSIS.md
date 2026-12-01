# Artificial Analysis-inspired feature gap analysis

**Status:** for owner review (DECISIONS #42). Planning only; nothing here is implemented or approved.
**Prepared:** 2026-12-01.
**Reference used:** Artificial Analysis's public website, read as a *human reference* only (P-3: no data copied, scraped or redistributed). Snapshot about 1 Dec 2026, latest changelog entry 30 Nov 2026.

**Caveat:** a few long methodology pages were only partly read. Points marked "(partly read)" need a re-check before we rely on them.

---

## 1. Ground rules for this comparison

1. **We do not copy Artificial Analysis.** No data, scores, rankings or presentation. We learn *what kinds of capability* a mature model-intelligence product offers, then design our own, with our own data and methodology.
2. **Their scale is not our starting point.** They re-measure every endpoint every 6 hours and run a large evaluation suite on every model. That costs real money every day. Each comparable capability here starts as a small, owner-approved, budget-capped version.
3. **No uniqueness claims.** Where we plan something they don't show (Khmer, local hardware, RAG), it is *a planned focus*, not a verified "unique" feature (CLAUDE.md).
4. **Separation of results.** External, platform-measured and community results are always stored and shown separately.

---

## 2. What Artificial Analysis offers today (summary)

| Area | What it does (paraphrased from their public pages) |
|---|---|
| Catalogue | ~770 LLMs listed (about 130 fully evaluated); model and provider pages; 500+ provider endpoints |
| Intelligence scoring | "Intelligence Index v5.0.2": 8 self-run evaluations in 4 equal categories (knowledge work, coding, science, general). Fixed settings (temperature, max tokens, zero-shot, retries). Several evaluations judged by LLM panels. Versioned methodology. Capability sub-indexes (finance, legal, health…), a multilingual index, and coding-agent / decision / cyber / openness indexes. |
| Performance testing | Output speed, time to first token / first answer token, end-to-end time, error rate, cache hit rate. Workloads of about 1k / 10k / 100k input tokens plus agentic sessions, all under concurrent load. **Every 6 hours** from one cloud region. Medians per run, averaged over 5 days. Independent test accounts and delisting rules for integrity. |
| Price | List prices per million tokens; blended price (7:2:1 cache-hit : input : output); **cost per task** (tokens actually used in evaluations × price) |
| History / trends | Progress index over time, output speed over time, dated changelog |
| Dashboards | Many comparison charts (intelligence vs cost per task, vs time per task, vs tokens; speed vs price; latency vs speed; context; openness; parameters); filters (open/proprietary, reasoning, modality, country); per-chart model selector; providers leaderboard |
| Media | Image, video, text-to-speech and 3D arenas rated with Elo from blind human votes; speech-to-text by word error rate |
| Other products | Model recommender, custom benchmark builder, micro-evals, data playground, search-API benchmark, inference system load tests |
| Data access | Paid data platform/API with redistribution only under a commercial package (see SOURCE_REVIEW_LOG) |

---

## 3. Gap analysis by required topic

Legend:
- **Have** = done in Phase 1
- **Plan** = in the revised roadmap
- **Later / No** = deliberately deferred or not planned

### 3.1 Automated data sources

| Capability | Artificial Analysis | Us today | Gap | Our approach | Phase |
|---|---|---|---|---|---|
| Model / provider / endpoint catalogue | Yes | **Have**: OpenRouter (601 models, 124 providers, 1,536 endpoints, 7,528 exact prices); Hugging Face metadata pending your approval | Coverage of models *not* on OpenRouter, and direct provider APIs | Hugging Face import (D-1…D-3); direct provider price pages/APIs only after a terms review per provider | 1 (HF), 2–3 (direct) |
| Source provenance per field | Not shown publicly | **Have**: claims with source, path and time; raw fingerprints; conflicts view | – | Show provenance in the UI | 2 |
| External benchmark results | Their own runs only | None | No benchmark data yet | Import only sources whose license allows it (candidate: LiveBench, CC BY 4.0 per README, to verify). Always labelled "external". | 4 |
| Openness / licensing facts | Openness index | **Have (pending import)**: license + origin, gated mode, observed openness | No scoring | Transparent openness *facts* first; any "index" only with a documented formula | 2 / 6 |

### 3.2 Synchronization

| Capability | Artificial Analysis | Us today | Gap | Our approach | Phase |
|---|---|---|---|---|---|
| Scheduled refresh | Continuous (6 h performance; changelog most days) | **Manual only** (P-8): idempotent, resumable, fresh-skip, dry runs | No schedule | Owner-approved schedule (e.g. daily models/providers, weekly endpoints) using the existing engine plus a small scheduler; the run history stays | 2 (decision) |
| Change detection / changelog | Dated changelog | **Have** (data level): claim history, price history, not-seen marking | No human-readable changelog | Generate "what changed" summaries from claims/prices per run | 2 |
| Failure handling | Not public | **Have**: retries, rate limits, partial success, per-item problems, crash recovery | – | Alerts/notifications on failed scheduled runs | 2 |

### 3.3 Benchmark evaluations

| Capability | Artificial Analysis | Us today | Gap | Our approach | Phase |
|---|---|---|---|---|---|
| Self-run evaluation suite | 8+ evaluations, many models, repeats, LLM judges | None | Everything | Evaluation engine (Python service + Inspect AI, P-5): datasets with versions, fixed settings, repeats, pass@k, judge labelling, per-item results, reproducibility metadata. **Start with a small, cheap, open suite** on a handful of models, with a budget cap per run. | 4 |
| Evaluation registry and methodology pages | Yes | Schema has benchmark concepts (design only) | Registry, versions | `benchmarks` with versions and methodology, following the benchmark methodology template in `templates/` | 4 |
| LLM-as-judge | Panels of 3 for some evaluations | None | – | Allowed only with the judge model, prompt and version recorded; always labelled "model-judged" (TESTING_AND_QUALITY) | 4 |
| Multilingual | 16-language index | None | – | **Focus area:** Khmer and Southeast Asian evaluation with human review (FEATURES N) | 5 |
| Agents / tools | Coding-agent index, agent performance | None | – | Agent evaluation module (Inspect AI agent tasks; sandboxing needs a Docker-free check) | 5 |

### 3.4 Performance testing

| Capability | Artificial Analysis | Us today | Gap | Our approach | Phase |
|---|---|---|---|---|---|
| Output speed, TTFT, end-to-end, error rate | Every 6 h, 3 workload sizes + agentic, concurrent load, 5-day averages | None. OpenRouter's own live figures are deliberately **not stored** (terms question). | All | **Our own probes:** owner-key (BYOK), budget-capped, scheduled at a low rate (e.g. daily) for a chosen shortlist; fixed prompts at 2–3 input sizes; medians + p90 with sample counts; region recorded. The methodology is published before any number is shown. | 3 (probes), 5 (schedule) |
| Local / self-hosted performance | System load tests (not read) | None | – | **Focus area:** Local AI Lab (Ollama/vLLM) on the owner's hardware: throughput vs concurrency, memory, GPU telemetry; hardware/runtime recorded | 5 |
| Measurement integrity | Independent accounts, delisting | – | – | Every measurement records endpoint, provider, time, region, prompt-set version and sample size; failures counted, not hidden | 3–5 |

### 3.5 Intelligence scoring

| Capability | Artificial Analysis | Us today | Gap | Our approach | Phase |
|---|---|---|---|---|---|
| Composite index | v5.0.2, 4 categories × 25%, versioned | None | All | A **transparent, versioned composite** built only from *our own* reproducible results (+ clearly separated licensed external results). Public formula, weights, CIs, per-model coverage. Never mixes index versions. | 6 (after enough data from Phase 4–5) |
| Capability sub-indexes | Finance, legal, health… | None | – | Domain subsets once evaluations exist, starting with Khmer/multilingual and RAG/citation quality | 6 |
| Cost per task | Tokens used in evaluations × price | **Have** the price half (exact prices) | Tokens per task | Record tokens per evaluation item (Phase 4) → cost per task per endpoint | 4 / 6 |

### 3.6 Historical data

| Capability | Artificial Analysis | Us today | Gap | Our approach | Phase |
|---|---|---|---|---|---|
| Price history | Not stated | **Have**: every price change kept (incl. tiers, time-of-day conditions) | UI | Price-over-time charts per endpoint/model | 2 |
| Catalogue history | Changelog | **Have**: claim history, listing status, sync runs | UI | "New / changed / disappeared" timelines | 2 |
| Performance history | Output speed over time | None | – | Time series from our probes | 5 |
| Score history / progress | Progress index over time | None | – | Index history per version; never re-scored silently | 6 |

### 3.7 Dashboard updates

| Capability | Artificial Analysis | Us today | Gap | Our approach | Phase |
|---|---|---|---|---|---|
| Catalogue, model and provider pages, filters | Yes | API in progress (slices 9–10) | All UI | Next.js catalogue, model/provider/endpoint pages, filters, freshness and source labels (FEATURES B–D) | 2 |
| Comparison charts | Many | None | – | Start with the ones our data supports honestly: price comparison, context, modalities, price history. Add speed/score charts only when we have our own measured data. | 2 → 5/6 |
| Recommender | Yes | None | – | Transparent recommender using verified data and stating missing evidence (FEATURES G) | 6 |
| Data API / downloads | Paid data platform | None | – | Only after OpenRouter/Hugging Face terms allow redistribution (DECISIONS #33) | 6 |

### 3.8 Areas we do not plan to copy

| Area | Why not (now) |
|---|---|
| Human-vote arenas (image/video/speech/3D) | They need many real users, anti-abuse, moderation and paid generation costs. FEATURES F is P2; reconsider after a public release. |
| Matching their evaluation breadth and 6-hourly cadence | Ongoing paid inference far beyond a $0/low budget; risk of an untrustworthy partial copy. We prefer fewer, reproducible measurements. |
| Their proprietary evaluations/datasets | Not available to us; we use open or our own datasets with clear licenses. |

---

## 4. Cost: how to estimate before approving anything

No number here is a quote. Every paid activity needs a **pilot run with a hard budget cap** and your approval (CLAUDE.md, DECISIONS #15).

- **Evaluation cost per run** ≈ Σ over models (items × repeats × (input tokens × input price + output tokens × output price)) + judge-model cost.
- **Performance probe cost per day** ≈ endpoints × requests per day × (prompt tokens × input price + output tokens × output price).
- Exact current prices are already in our database, so each estimate can be computed *before* a run. The plan is for the system to show the estimate and refuse to start above the approved cap.

---

## 5. Decisions this analysis raises (for the roadmap review)

1. Scheduled sync cadence (changes P-8).
2. Budget model for paid measurement, e.g. a monthly cap, plus which models are on the shortlist.
3. First evaluation suite: which open datasets and how many models.
4. Whether and when to start our own performance probes (needs your OpenRouter key, BYOK).
5. Public release prerequisites: OpenRouter/Hugging Face terms review (DECISIONS #33) before any public dashboard or data download.
