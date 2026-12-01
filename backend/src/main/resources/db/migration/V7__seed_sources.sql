-- =============================================================================
-- V7: Seed the source registry with the three sources reviewed on 2026-12-01
-- -----------------------------------------------------------------------------
-- Facts and decisions: docs/SOURCE_REVIEW_LOG.md, docs/DECISIONS.md.
--   OpenRouter          : sync enabled; reuse "review_required" (private use OK; public/commercial
--                         display needs a terms review first, DECISIONS #33).
--   Hugging Face        : sync enabled; reuse "review_required" (metadata is creator-provided;
--                         each repository has its own license).
--   Artificial Analysis : link only, never synced (P-3). The CHECK constraint in V1 makes it
--                         impossible to enable syncing while it is link_only.
-- =============================================================================

INSERT INTO sources (source_key, display_name, source_type, official_docs_url, terms_url,
                     reuse_status, sync_enabled, attribution_text, last_reviewed_at, notes)
VALUES
    ('openrouter', 'OpenRouter', 'aggregator_api',
     'https://openrouter.ai/docs/api/api-reference/models/list-all-models-and-their-properties',
     'https://openrouter.ai/terms',
     'review_required', true,
     'Model, provider and pricing data: OpenRouter',
     DATE '2026-12-01',
     'Anonymous catalogue GETs only in Phase 1. benchmarks.* (incl. Artificial Analysis) is removed before storage. '
     || 'Public or commercial display requires a terms review / permission first.'),

    ('huggingface', 'Hugging Face Hub', 'model_hub',
     'https://huggingface.co/docs/hub/en/api',
     'https://huggingface.co/terms-of-service',
     'review_required', true,
     'Model metadata: Hugging Face model cards (by each repository author)',
     DATE '2026-12-01',
     'Selected metadata only (allow-listed creators + OpenRouter-linked repos, P-11). '
     || 'README/model-card text is not copied; link to the card instead.'),

    ('artificial_analysis', 'Artificial Analysis', 'reference_only',
     'https://artificialanalysis.ai/data-api/docs',
     'https://artificialanalysis.ai/terms-of-use',
     'link_only', false,
     'Artificial Analysis (external link only)',
     DATE '2026-12-01',
     'Free tier is internal-use only with no redistribution. Not integrated, not scraped (P-3).');
