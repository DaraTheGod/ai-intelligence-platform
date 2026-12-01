# API Design — Initial Proposal

Use `/api/v1`. Exact route names can change after review.

## Catalogue
- `GET /api/v1/models`
- `GET /api/v1/models/{modelId}`
- `GET /api/v1/models/{modelId}/endpoints`
- `GET /api/v1/providers`
- `GET /api/v1/providers/{providerId}`
- `GET /api/v1/endpoints/{endpointId}`
- `GET /api/v1/models/compare?ids=...`

Common list query parameters:
- `q`
- `provider`
- `modality`
- `openness`
- `sort`
- `page`
- `size`

Return pagination metadata and source/update information.

## Sources and synchronization (admin-only)
- `GET /api/v1/admin/sources`
- `POST /api/v1/admin/sources/{sourceId}/sync`
- `GET /api/v1/admin/sync-runs`
- `GET /api/v1/admin/sync-runs/{runId}`

Protect administrative routes with explicit authorization.

## Playground and inference
- `POST /api/v1/inference`
- `GET /api/v1/inference/runs`
- `GET /api/v1/inference/runs/{runId}`
- `POST /api/v1/prompts`
- `GET /api/v1/prompts`
- `GET /api/v1/prompts/{promptId}`
- `PATCH /api/v1/prompts/{promptId}`
- `DELETE /api/v1/prompts/{promptId}`

Request should identify an endpoint/model, messages, supported parameters, and optional streaming setting. The backend must validate that the selected endpoint supports the requested operation.

## Experiments (later)
- `POST /api/v1/datasets`
- `POST /api/v1/datasets/{datasetId}/versions`
- `POST /api/v1/experiments`
- `POST /api/v1/experiments/{experimentId}/runs`
- `GET /api/v1/experiments/{experimentId}/runs`
- `GET /api/v1/experiment-runs/{runId}`

Long-running experiment execution should return a run ID and status rather than holding an HTTP request open.

## API conventions
- Consistent error envelope with machine-readable code and safe message.
- Request validation and clear 4xx/5xx behavior.
- Pagination for collection routes.
- OpenAPI documentation.
- Rate limits for expensive operations.
- Correlation/request ID in logs.
- Do not expose internal stack traces or provider secrets.
- Document idempotency for create/run operations where retry is possible.
