-- =============================================================================
-- V8: Price tier conditions (decision P-14, DECISIONS.md #40)
-- -----------------------------------------------------------------------------
-- The first real OpenRouter sync found price tiers that depend on TIME OF DAY,
-- e.g. {"utc_start": 1400, "utc_end": 0} or with "utc_days", next to tiers by
-- input size (min_prompt_tokens, already stored in tier_min_prompt_tokens).
--
-- tier_conditions stores such conditions EXACTLY as received (original keys and
-- values). The values are deliberately NOT interpreted (e.g. whether 1400 means
-- 14:00 UTC) until the source documents their meaning.
--   NULL = no extra condition (base price or an input-size tier only).
-- =============================================================================

ALTER TABLE endpoint_prices
    ADD COLUMN tier_conditions jsonb
        CHECK (tier_conditions IS NULL OR (jsonb_typeof(tier_conditions) = 'object' AND tier_conditions <> '{}'::jsonb));

COMMENT ON COLUMN endpoint_prices.tier_conditions IS
    'Extra tier conditions exactly as stated by the source (e.g. utc_start/utc_end/utc_days); not interpreted.';

-- "One current price" now also depends on the tier conditions.
DROP INDEX ux_endpoint_prices_current;
CREATE UNIQUE INDEX ux_endpoint_prices_current
    ON endpoint_prices (endpoint_id, component_raw, (COALESCE(tier_min_prompt_tokens, 0)),
                        (COALESCE(tier_conditions, '{}'::jsonb)))
    WHERE valid_to IS NULL;
