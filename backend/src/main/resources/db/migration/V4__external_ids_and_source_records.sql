-- =============================================================================
-- V4: External identifiers and source records (provenance)
-- -----------------------------------------------------------------------------
-- external_ids   : every identifier a source uses for one of OUR entities, e.g.
--                    OpenRouter "qwen/qwen3-14b"        -> model X
--                    Hugging Face "Qwen/Qwen3-14B"      -> variant Y of model X
--                  Identity matching across sources uses ONLY these (decision P-12).
-- source_records : the latest sanitized raw payload of each external item + its fingerprint
--                  (SHA-256). Same fingerprint on the next sync = nothing changed = no writes.
-- =============================================================================

CREATE TABLE external_ids (
    id                      uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    source_id               uuid        NOT NULL REFERENCES sources (id),
    id_type                 text        NOT NULL CHECK (id_type IN (
                              'openrouter_model_id', 'openrouter_canonical_slug', 'openrouter_alias',
                              'openrouter_author', 'openrouter_provider_slug', 'openrouter_provider_name',
                              'openrouter_endpoint_tag', 'hf_repo_id', 'hf_author')),
    external_id             text        NOT NULL,   -- exactly as the source wrote it (original casing)
    external_id_normalized  text        NOT NULL,   -- trimmed + lowercased, used for matching
    -- Exactly ONE of the following targets is set (enforced below).
    organization_id         uuid        REFERENCES organizations (id),
    provider_id             uuid        REFERENCES providers (id),
    model_id                uuid        REFERENCES models (id),
    model_variant_id        uuid        REFERENCES model_variants (id),
    endpoint_id             uuid,       -- foreign key added in V6 (endpoints table is created there)
    -- How this link was established (auditable identity decisions, P-12).
    match_method            text        NOT NULL DEFAULT 'source_native' CHECK (match_method IN
                              ('source_native', 'explicit_reference', 'exact_slug', 'owner_confirmed')),
    first_seen_at           timestamptz NOT NULL DEFAULT now(),
    last_seen_at            timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT ck_external_ids_one_target
        CHECK (num_nonnulls(organization_id, provider_id, model_id, model_variant_id, endpoint_id) = 1),
    CONSTRAINT ck_external_ids_normalized
        CHECK (external_id_normalized = lower(btrim(external_id))),
    CONSTRAINT ux_external_ids UNIQUE (source_id, id_type, external_id_normalized)
);
CREATE INDEX ix_external_ids_org      ON external_ids (organization_id)  WHERE organization_id  IS NOT NULL;
CREATE INDEX ix_external_ids_provider ON external_ids (provider_id)      WHERE provider_id      IS NOT NULL;
CREATE INDEX ix_external_ids_model    ON external_ids (model_id)         WHERE model_id         IS NOT NULL;
CREATE INDEX ix_external_ids_variant  ON external_ids (model_variant_id) WHERE model_variant_id IS NOT NULL;
CREATE INDEX ix_external_ids_endpoint ON external_ids (endpoint_id)      WHERE endpoint_id      IS NOT NULL;
-- Cross-source matching looks up by normalized id regardless of source.
CREATE INDEX ix_external_ids_normalized ON external_ids (external_id_normalized);

CREATE TABLE source_records (
    id                      uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    source_id               uuid        NOT NULL REFERENCES sources (id),
    record_type             text        NOT NULL CHECK (record_type IN (
                              'openrouter_model', 'openrouter_provider', 'openrouter_model_endpoints', 'hf_model')),
    external_id             text        NOT NULL,
    external_id_normalized  text        NOT NULL,
    external_ref_id         uuid        REFERENCES external_ids (id),
    source_url              text,
    retrieved_at            timestamptz NOT NULL,   -- when WE fetched it
    first_retrieved_at      timestamptz NOT NULL,
    source_updated_at       timestamptz,            -- when the SOURCE says it changed (if it says)
    raw_payload             jsonb       NOT NULL,   -- sanitized: no third-party benchmark data
    payload_hash            text        NOT NULL CHECK (payload_hash ~ '^[0-9a-f]{64}$'),   -- SHA-256 hex
    normalization_version   integer     NOT NULL CHECK (normalization_version > 0),
    last_sync_run_id        uuid        REFERENCES sync_runs (id),
    created_at              timestamptz NOT NULL DEFAULT now(),
    updated_at              timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT ck_source_records_normalized
        CHECK (external_id_normalized = lower(btrim(external_id))),
    -- Decision P-3, enforced by the database as a second line of defence: no benchmark/Artificial
    -- Analysis data may ever be stored, even if application code had a bug.
    CONSTRAINT ck_source_records_no_benchmarks
        CHECK (NOT (raw_payload ? 'benchmarks')),
    CONSTRAINT ck_source_records_no_artificial_analysis
        CHECK (position('"artificial_analysis"' IN raw_payload::text) = 0),
    CONSTRAINT ux_source_records UNIQUE (source_id, record_type, external_id_normalized)
);
CREATE INDEX ix_source_records_external_ref ON source_records (external_ref_id);
CREATE TRIGGER trg_source_records_updated_at BEFORE UPDATE ON source_records
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();
