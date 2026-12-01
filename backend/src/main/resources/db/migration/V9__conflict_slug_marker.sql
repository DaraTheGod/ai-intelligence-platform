-- =============================================================================
-- V9: data correction (DECISIONS #59). No schema change.
-- A Hugging Face repo named by SEVERAL OpenRouter models (an unresolved "conflicting_explicit_reference", waiting
-- for owner review) used to get a new model with a plain numeric suffix, e.g. "mistralai/voxtral-small-24b-25072",
-- which reads like a version number. Such models now get the "~hf" marker used by the other conflict cases
-- (IdentityResolver). This renames models created by the old rule. Idempotent; touches nothing else.
-- =============================================================================
UPDATE models m
SET slug = substring(v.variant_key FROM length('huggingface:') + 1) || '~hf'
FROM model_variants v
WHERE v.model_id = m.id
  AND v.variant_key LIKE 'huggingface:%'
  AND m.merged_into_model_id IS NULL
  AND m.slug ~ '[0-9]$'
  AND m.slug <> substring(v.variant_key FROM length('huggingface:') + 1)
  AND left(m.slug, length(v.variant_key) - length('huggingface:')) = substring(v.variant_key FROM length('huggingface:') + 1)
  AND substring(m.slug FROM length(v.variant_key) - length('huggingface:') + 1) ~ '^[0-9]+$'
  AND EXISTS (SELECT 1 FROM identity_match_candidates c
              WHERE c.reason = 'conflicting_explicit_reference' AND m.id IN (c.model_a_id, c.model_b_id))
  AND NOT EXISTS (SELECT 1 FROM models t WHERE t.slug = substring(v.variant_key FROM length('huggingface:') + 1) || '~hf');
