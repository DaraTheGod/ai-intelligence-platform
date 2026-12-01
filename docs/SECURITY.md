# Security, Privacy, and Cost Controls

## 1. API keys and secrets
- Never place provider keys in frontend JavaScript, local storage, URL parameters, or logs.
- Prefer a dedicated secret manager when available.
- If secrets are stored in the database, encrypt them with an application key held outside the database and document rotation/recovery.
- Show a key only once when added; allow revoke/replace.
- Scope access to the owning user and authorized backend services.

## 2. Authentication and authorization
- Use a maintained authentication solution.
- Enforce ownership checks on prompts, runs, datasets, and experiments.
- Apply role-based access for admin source sync and platform configuration.
- Do not rely on frontend route hiding as authorization.

## 3. User content
- Treat prompts, uploaded datasets, and retrieved documents as untrusted input.
- Protect against prompt injection in evaluation workflows.
- Do not execute user-provided code in the main application process.
- Define file type, size, row count, and parsing limits.
- Provide retention, export, and deletion policies.

## 4. Logs and observability
- Redact API keys, authorization headers, and sensitive prompt data by default.
- Separate operational logs from user-visible run history.
- Use correlation IDs.
- Do not log full model responses unless retention is explicitly configured.

## 5. Paid usage
- Show the selected provider/endpoint and available pricing before a run.
- Show a warning when price is unknown.
- Require explicit user action for paid requests.
- Set per-request output limits and sensible timeouts.
- Consider user-configurable budgets and daily caps before public release.
- Never run large benchmark batches by default.

## 6. External data and licensing
- Track data source and terms.
- Do not redistribute third-party datasets or rankings without permission.
- Provide attribution where required.
- Support source removal/correction if a source requests it.
- Keep imported public metadata distinct from proprietary data.

## 7. Threat model to review
- Credential theft.
- Cross-user data leakage.
- SSRF through user-configured endpoints.
- Prompt injection and malicious dataset content.
- Resource exhaustion through batch runs.
- Provider abuse and cost spikes.
- Malicious file uploads.
- Unauthorized public sharing.
- Supply-chain vulnerabilities.

Before public launch, perform a dedicated security review and dependency audit.
