# Prompt 03 — Implement Phase 3: AI Development

Only start after Phase 2 is reviewed and approved.

Implement:
- Secure provider credential management for the approved first provider.
- Backend-only OpenRouter inference adapter.
- Model playground.
- Prompt save/edit/delete.
- Request history.
- Usage and cost tracking.
- Side-by-side comparison if it fits the approved scope.

Requirements:
- Never expose credentials to the browser.
- Do not log secrets.
- Show provider/model/endpoint and pricing context before running.
- Warn if cost is unknown.
- Require an explicit user action for every paid request.
- Enforce output limits, timeouts, and error handling.
- Label estimated costs versus provider-reported costs.
- Test provider failures, rate limits, timeouts, and authorization.
- Update docs and implementation log.

Do not begin Phase 4.
