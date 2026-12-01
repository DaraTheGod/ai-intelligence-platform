# Testing and Data Quality Strategy

## 1. Backend tests
- Unit tests for normalization, validation, pricing conversion, and domain rules.
- Integration tests for PostgreSQL repositories and migrations.
- Contract tests using saved/mock source API responses.
- Provider adapter tests for success, timeout, rate limit, malformed response, and authentication failure.
- Authorization tests for user-owned resources.

## 2. Frontend tests
- Component tests for filters, model details, compare, and playground states.
- API error and loading-state tests.
- End-to-end tests for core journeys.
- Accessibility checks for keyboard and screen-reader basics.

## 3. Evaluation service tests
- Unit tests for metric calculations.
- Fixture-based tests for evaluator output parsing.
- Deterministic tests using fixed datasets and mock model responses.
- Integration tests against a local/mock endpoint.
- Cost guard tests preventing accidental large jobs.

## 4. Data quality checks
- Required identity fields are present.
- External IDs are unique within a source/namespace.
- Prices have currency, unit, and source timestamp.
- Context windows are positive integers when present.
- Modalities use controlled vocabulary.
- Model/provider/endpoint foreign keys are valid.
- Duplicate source records are detected.
- Stale data is labelled.
- Conflicting source values are retained with provenance rather than silently overwritten.

## 5. Benchmark quality
Every benchmark record should define:
- task and intended capability
- dataset/version
- metric and direction
- evaluation procedure
- sample size if known
- model version/endpoint
- date and runtime details
- source and license
- known limitations

Do not compare scores from different benchmark versions or protocols as if they were equivalent.

## 6. Performance and reliability
- Measure catalogue sync duration and error rate.
- Measure API latency and database query performance.
- Test pagination with large fixture sets.
- Test provider timeout and rate-limit behavior.
- Test cancellation and partial completion for batch runs.

## 7. Release checklist
- Tests run and results reported.
- Migrations tested from a clean database.
- Secrets absent from repository.
- `.env.example` is complete but contains no real values.
- Documentation matches implementation.
- Data-source terms reviewed.
- Cost limits enabled for paid integrations.
- Known limitations documented.
