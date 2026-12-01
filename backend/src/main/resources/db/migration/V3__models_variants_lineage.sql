-- =============================================================================
-- V3: Models, model variants, lineage, modalities
-- -----------------------------------------------------------------------------
-- models           : the canonical identity of ONE trained model (base and instruct are different
--                    models). A model may have zero endpoints (e.g. Hugging Face-only models).
-- model_variants   : concrete forms/releases of the SAME model: an OpenRouter listing, a dated API
--                    snapshot, the original weights repo, quantized weights (later: Ollama GGUF).
-- model_lineage    : "model A is a finetune/adapter/merge of model B" (from Hugging Face base_model tags).
-- model_modalities : input/output modalities with a controlled vocabulary and where they came from.
-- The *displayed* values on models are chosen from field_claims (V5) by a documented precedence rule.
-- =============================================================================

CREATE TABLE models (
    id                       uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    -- Our own stable identifier "namespace/name", lowercase. Not tied to any one source.
    slug                     text        NOT NULL UNIQUE
                               CHECK (slug = lower(slug) AND slug ~ '^[^/\s]+/[^/\s]+$'),
    display_name             text        NOT NULL,
    creator_organization_id  uuid        REFERENCES organizations (id),
    model_kind               text        NOT NULL DEFAULT 'model' CHECK (model_kind IN ('model', 'router')),
    description              text,       -- OpenRouter description only; Hugging Face README text is NOT copied
    context_length_tokens    bigint      CHECK (context_length_tokens > 0),
    knowledge_cutoff         text,       -- kept exactly as the source wrote it (format varies)
    release_date             date,       -- stays NULL unless a source states a real release date
    openness_status          text        NOT NULL DEFAULT 'unknown' CHECK (openness_status IN
                               ('unknown', 'open_weights', 'open_weights_gated', 'api_only_observed')),
    -- Set when this row was merged into another model (owner-confirmed). The row is kept so old links redirect.
    merged_into_model_id     uuid        REFERENCES models (id),
    listing_status           text        NOT NULL DEFAULT 'listed' CHECK (listing_status IN ('listed', 'not_seen')),
    last_seen_at             timestamptz,
    created_at               timestamptz NOT NULL DEFAULT now(),
    updated_at               timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT ck_models_not_merged_into_self CHECK (merged_into_model_id IS NULL OR merged_into_model_id <> id)
);
CREATE INDEX ix_models_creator ON models (creator_organization_id);
CREATE INDEX ix_models_merged_into ON models (merged_into_model_id) WHERE merged_into_model_id IS NOT NULL;
CREATE INDEX ix_models_display_name_lower ON models (lower(display_name));
CREATE TRIGGER trg_models_updated_at BEFORE UPDATE ON models
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

CREATE TABLE model_variants (
    id                         uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    model_id                   uuid        NOT NULL REFERENCES models (id),
    variant_type               text        NOT NULL CHECK (variant_type IN
                                 ('api_listing', 'api_snapshot', 'weights_original', 'weights_quantized')),
    -- Natural key, format "<source_key>:<external id lowercased>", e.g. "huggingface:qwen/qwen3-14b".
    variant_key                text        NOT NULL UNIQUE CHECK (variant_key = lower(variant_key)),
    display_name               text,
    format                     text        CHECK (format IN ('safetensors', 'gguf', 'pytorch', 'onnx', 'mlx', 'other')),
    quantization               text,
    -- Parameter count only from a stated source (Hugging Face safetensors.total), with its origin.
    parameter_count            bigint      CHECK (parameter_count > 0),
    parameter_count_origin     text        CHECK (parameter_count_origin IN ('hf_safetensors_total')),
    -- License exactly as stated, plus WHERE it was stated.
    license_value              text,
    license_name               text,       -- for custom licenses ("other" + name)
    license_link               text,
    license_origin             text        CHECK (license_origin IN ('hf_card_data', 'hf_tag', 'hf_top_level')),
    gated_mode                 text        CHECK (gated_mode IN ('none', 'auto', 'manual')),   -- NULL = unknown
    repo_sha                   text,
    pipeline_tag               text,
    library_name               text,
    languages                  jsonb       CHECK (languages IS NULL OR jsonb_typeof(languages) = 'array'),
    tags                       jsonb       CHECK (tags IS NULL OR jsonb_typeof(tags) = 'array'),
    source_created_at          timestamptz,   -- e.g. HF repo creation (NOT a release date)
    source_last_modified_at    timestamptz,
    listing_status             text        NOT NULL DEFAULT 'listed' CHECK (listing_status IN ('listed', 'not_seen')),
    last_seen_at               timestamptz,
    created_at                 timestamptz NOT NULL DEFAULT now(),
    updated_at                 timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT ck_model_variants_param_origin
        CHECK ((parameter_count IS NULL) = (parameter_count_origin IS NULL)),
    CONSTRAINT ck_model_variants_license_origin
        CHECK (license_value IS NULL OR license_origin IS NOT NULL)
);
CREATE INDEX ix_model_variants_model ON model_variants (model_id);
CREATE TRIGGER trg_model_variants_updated_at BEFORE UPDATE ON model_variants
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

CREATE TABLE model_lineage (
    id               uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    child_model_id   uuid        NOT NULL REFERENCES models (id),
    parent_model_id  uuid        NOT NULL REFERENCES models (id),
    -- Quantized weights are a VARIANT of the same model, so "quantization" is deliberately not a lineage relation.
    relation         text        NOT NULL CHECK (relation IN ('finetune', 'adapter', 'merge', 'distillation', 'other')),
    evidence         text        NOT NULL CHECK (evidence IN ('hf_base_model_tag', 'hf_card_data_base_model', 'owner_confirmed')),
    source_id        uuid        NOT NULL REFERENCES sources (id),
    created_at       timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT ck_model_lineage_not_self CHECK (child_model_id <> parent_model_id),
    CONSTRAINT ux_model_lineage UNIQUE (child_model_id, parent_model_id, relation)
);
CREATE INDEX ix_model_lineage_parent ON model_lineage (parent_model_id);

CREATE TABLE model_modalities (
    model_id      uuid NOT NULL REFERENCES models (id) ON DELETE CASCADE,
    direction     text NOT NULL CHECK (direction IN ('input', 'output')),
    modality      text NOT NULL CHECK (modality IN ('text', 'image', 'audio', 'video', 'file', 'embeddings', 'other')),
    derived_from  text NOT NULL CHECK (derived_from IN ('openrouter_architecture', 'hf_pipeline_tag_mapping')),
    raw_value     text NOT NULL,     -- the source's original word, e.g. "image" or "image-text-to-text"
    PRIMARY KEY (model_id, direction, modality, derived_from)
);
CREATE INDEX ix_model_modalities_lookup ON model_modalities (direction, modality);
