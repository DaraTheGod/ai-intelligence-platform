-- =============================================================================
-- V6: Endpoints and prices
-- -----------------------------------------------------------------------------
-- endpoints       : a model (optionally a specific variant) served by a provider, reached through
--                   an access route (access_source: OpenRouter now; a direct provider API later).
-- endpoint_prices : exact prices (decision P-10). The original string is kept next to an exact
--                   NUMERIC value. A changed price closes the old row (valid_to) and opens a new one,
--                   so price history is never lost.
-- =============================================================================

CREATE TABLE endpoints (
    id                     uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    model_id               uuid        NOT NULL REFERENCES models (id),
    model_variant_id       uuid        REFERENCES model_variants (id),
    provider_id            uuid        REFERENCES providers (id),   -- NULL if the provider name could not be matched
    access_source_id       uuid        NOT NULL REFERENCES sources (id),
    external_model_id      text        NOT NULL,   -- as the source wrote it, incl. offering suffix, e.g. 'x/y:free'
    external_tag           text        NOT NULL,   -- the source's endpoint tag, e.g. '<provider>/<quantization>'
    offering_variant       text        CHECK (offering_variant ~ '^[a-z0-9][a-z0-9_-]*$'),   -- 'free', 'batch', ...
    provider_name_raw      text        NOT NULL,   -- provider name exactly as the source wrote it
    display_name           text,
    quantization           text,
    context_length_tokens  bigint      CHECK (context_length_tokens > 0),
    max_prompt_tokens      bigint      CHECK (max_prompt_tokens > 0),
    max_completion_tokens  bigint      CHECK (max_completion_tokens > 0),
    supported_parameters   jsonb       CHECK (supported_parameters IS NULL OR jsonb_typeof(supported_parameters) = 'array'),
    status_raw             integer,    -- the source's status code, stored as-is (its meaning is undocumented)
    listing_status         text        NOT NULL DEFAULT 'listed' CHECK (listing_status IN ('listed', 'not_seen')),
    last_seen_at           timestamptz,
    created_at             timestamptz NOT NULL DEFAULT now(),
    updated_at             timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT ux_endpoints UNIQUE (access_source_id, external_model_id, external_tag)
);
CREATE INDEX ix_endpoints_model    ON endpoints (model_id);
CREATE INDEX ix_endpoints_provider ON endpoints (provider_id);
CREATE INDEX ix_endpoints_variant  ON endpoints (model_variant_id) WHERE model_variant_id IS NOT NULL;
CREATE TRIGGER trg_endpoints_updated_at BEFORE UPDATE ON endpoints
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- Now that endpoints exist, complete the foreign keys prepared in V4 and V5.
ALTER TABLE external_ids ADD CONSTRAINT fk_external_ids_endpoint
    FOREIGN KEY (endpoint_id) REFERENCES endpoints (id);
ALTER TABLE field_claims ADD CONSTRAINT fk_field_claims_endpoint
    FOREIGN KEY (endpoint_id) REFERENCES endpoints (id);
CREATE INDEX ix_field_claims_endpoint ON field_claims (endpoint_id) WHERE endpoint_id IS NOT NULL;

CREATE TABLE endpoint_prices (
    id                      uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    endpoint_id             uuid        NOT NULL REFERENCES endpoints (id) ON DELETE CASCADE,
    component               text        NOT NULL CHECK (component IN (
                              'prompt', 'completion', 'request', 'image', 'image_output', 'image_token',
                              'audio', 'audio_output', 'input_audio_cache', 'input_cache_read',
                              'input_cache_write', 'input_cache_write_1h', 'internal_reasoning',
                              'web_search', 'discount', 'other')),
    component_raw           text        NOT NULL,   -- the source's original key, e.g. 'input_cache_read'
    unit                    text        NOT NULL CHECK (unit IN
                              ('per_token', 'per_request', 'per_image', 'per_search', 'ratio', 'unknown')),
    currency                text        NOT NULL DEFAULT 'USD' CHECK (currency ~ '^[A-Z]{3}$'),
    -- Exact decimal (unbounded NUMERIC = no rounding). NULL when unknown or variable.
    amount                  numeric     CHECK (amount IS NULL OR amount >= 0),
    raw_value               text        NOT NULL,   -- e.g. "0.00000006" or "-1", exactly as received
    is_variable             boolean     NOT NULL DEFAULT false,   -- source says "-1" = price varies
    tier_min_prompt_tokens  bigint      CHECK (tier_min_prompt_tokens > 0),   -- tiered pricing; NULL = base tier
    valid_from              timestamptz NOT NULL,
    valid_to                timestamptz,                          -- NULL = current price
    source_record_id        uuid        REFERENCES source_records (id),
    CONSTRAINT ck_endpoint_prices_time_order CHECK (valid_to IS NULL OR valid_to > valid_from),
    CONSTRAINT ck_endpoint_prices_variable_has_no_amount CHECK (NOT is_variable OR amount IS NULL)
);
-- Only ONE current price per (endpoint, component, tier).
CREATE UNIQUE INDEX ux_endpoint_prices_current
    ON endpoint_prices (endpoint_id, component_raw, (COALESCE(tier_min_prompt_tokens, 0)))
    WHERE valid_to IS NULL;
CREATE INDEX ix_endpoint_prices_endpoint ON endpoint_prices (endpoint_id, valid_from DESC);
