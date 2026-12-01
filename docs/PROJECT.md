# Product Requirements Document

## 1. Product summary

Build an integrated platform for discovering AI models, using them through a unified development interface, and running reproducible AI evaluations.

The platform combines three areas that are often handled by separate tools:

- **Intelligence:** model/provider catalogue, capability and benchmark information, price and performance comparisons.
- **Development:** model access, routing, playground, prompt experiments, API usage and cost tracking.
- **Research:** evaluation datasets, experiment runs, RAG and agent evaluation, local inference tests, and Khmer-language benchmarks.

## 2. Problem statement

Developers and researchers often need to visit multiple services to answer basic questions:

- Which models exist and which providers host them?
- What are the model's capabilities, context limits, modalities, and costs?
- Which endpoint is suitable for a particular workload?
- How does a model behave on my own test cases?
- Does my RAG pipeline retrieve the right passages and cite them correctly?
- How does a local model perform on my hardware?
- How well do models understand and generate Khmer?

The platform should connect discovery to actual testing. A catalogue entry should be actionable: a user can inspect a model, compare endpoints, test it, and save an experiment.

## 3. Product goals

1. Provide a normalized catalogue of models, providers, and endpoints.
2. Display source-attributed metadata, pricing, and external benchmark information.
3. Let a user test supported models through one interface.
4. Track usage, latency, token counts, and estimated costs where the provider returns reliable data.
5. Let users create and rerun evaluation experiments.
6. Provide a focused RAG evaluation workflow.
7. Support local inference systems such as Ollama and vLLM.
8. Build a credible Khmer and multilingual evaluation capability over time.
9. Make results reproducible and clearly distinguish source data from measured results.

## 4. Non-goals for the first release

- Rebuilding every Artificial Analysis feature or copying its proprietary presentation/data.
- Training foundation models.
- Building a general-purpose cloud GPU marketplace.
- Hosting every provider integration on day one.
- Public user-generated rankings without methodology, moderation, and abuse controls.
- Enterprise billing, team administration, or SSO in the MVP.
- Supporting every media modality at launch.
- Claiming scientific validity for an evaluation before its dataset and methodology are documented.

## 5. Target users

### Primary
- Individual AI developers who test several models/providers.
- Students and researchers who compare model behavior.
- Developers building RAG and agent applications.
- Developers experimenting with local models.

### Secondary
- Teams evaluating model choices for an application.
- Khmer-language AI researchers and developers.
- Educators who need repeatable model evaluation exercises.

## 6. Main user journeys

### Journey A — Discover and compare
1. Open Models.
2. Search/filter models by provider, modality, context, openness, or other verified metadata.
3. Open a model detail page.
4. Compare it with one or more alternatives.
5. Inspect endpoint availability, pricing, and benchmark provenance.
6. Open it in the Playground.

### Journey B — Test models
1. Select one or more models/endpoints.
2. Enter a prompt and optional system instructions.
3. Configure supported parameters.
4. Run the request.
5. Compare outputs, latency, tokens, and estimated cost.
6. Save the prompt/run to a workspace.

### Journey C — Evaluate an application
1. Create a dataset or import test cases.
2. Select an evaluation template.
3. Configure model/application endpoint and scoring rubric.
4. Run a small test batch.
5. Review per-case outputs, scores, errors, and costs.
6. Save the experiment and compare later runs.

### Journey D — Evaluate RAG
1. Create a RAG project.
2. Add test questions and expected answers/relevant source references.
3. Connect a supported RAG endpoint or import retrieval traces.
4. Run retrieval and answer evaluation.
5. Inspect retrieval quality, faithfulness, answer relevance, and citation accuracy.
6. Compare chunking, embedding, reranking, and generation configurations.

### Journey E — Benchmark local AI
1. Register an Ollama or vLLM endpoint.
2. Select a model and workload.
3. Run a controlled benchmark.
4. Record hardware/software configuration.
5. Review throughput, latency, memory, concurrency, and failures.
6. Compare runs on the same hardware/configuration.

## 7. Product principles

- **Evidence first:** show where data came from and when it was collected.
- **Reproducibility:** store dataset version, model endpoint, parameters, code version where possible, and evaluation method.
- **Honest unknowns:** unknown values remain unknown.
- **Practicality:** move from model discovery to real testing.
- **User control:** users own their API keys, datasets, and experiment settings.
- **Cost awareness:** make cost and paid usage visible before execution.
- **Local-first option:** support local inference without requiring cloud providers.
- **Khmer as a real evaluation domain:** create documented datasets and careful human review, not superficial translation-only tests.

## 8. Success metrics

Initial product metrics:
- Percentage of catalogue records with source and last-updated metadata.
- Successful model/provider synchronization rate.
- Model detail to playground conversion.
- Successful playground request rate.
- Percentage of runs with usable latency/token/cost metadata.
- Experiment rerun reproducibility rate.
- RAG evaluation cases with traceable source references.
- Number of reviewed Khmer benchmark examples and agreement rate between annotators.

Do not optimize for raw model count at the expense of data quality.

## 9. MVP definition

The first usable release should include:
- Model and provider catalogue sourced from approved APIs.
- Model detail page with endpoint and source metadata.
- Basic search/filter and compare.
- One inference integration (OpenRouter).
- Playground for one model at a time, then side-by-side comparison.
- Request history and basic usage tracking.
- User workspace for saved prompts and runs.

RAG, local benchmarking, and Khmer evaluation follow after the foundation is stable.
