# Prompt 06 — Review an Implementation Milestone

Review the current changes as a senior engineer who did not write them.

Check:
1. Correctness and edge cases.
2. Security and authorization.
3. API-key and secret leakage.
4. Data provenance and normalization.
5. Duplicate records and idempotency.
6. Database migrations and rollback implications.
7. Error handling, retries, timeouts, and rate limits.
8. Performance and unnecessary complexity.
9. Test coverage and whether tests genuinely exercise behavior.
10. Documentation accuracy.
11. Any scope creep beyond the approved phase.

Do not make changes immediately. First report findings grouped by:
- Critical
- High
- Medium
- Low
- Suggestions

For each finding, provide file/line, impact, and a concrete fix. Wait for my approval before applying changes.
