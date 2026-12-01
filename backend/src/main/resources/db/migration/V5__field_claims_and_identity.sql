-- =============================================================================
-- V5: Field-level provenance ("claims") and identity review
-- -----------------------------------------------------------------------------
-- field_claims               : one fact about one entity, from one source, at one time, e.g.
--                              "variant Y license = apache-2.0, from Hugging Face $.cardData.license,
--                               observed 2026-12-01T10:02Z". A changed value closes the old claim
--                              (superseded_at) and adds a new one, so history is kept.
-- field_conflicts_v (view)   : current claims that disagree for the same entity + field.
-- identity_match_candidates  : "these two models MAY be the same", for the OWNER to decide (P-12).
--                              Nothing is ever merged automatically from here.
-- model_merge_log            : audit trail of owner-confirmed merges.
-- =============================================================================

CREATE TABLE field_claims (
    id                uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    subject_type      text        NOT NULL CHECK (subject_type IN
                        ('organization', 'provider', 'model', 'model_variant', 'endpoint')),
    organization_id   uuid        REFERENCES organizations (id),
    provider_id       uuid        REFERENCES providers (id),
    model_id          uuid        REFERENCES models (id),
    model_variant_id  uuid        REFERENCES model_variants (id),
    endpoint_id       uuid,       -- foreign key added in V6
    field_key         text        NOT NULL CHECK (field_key ~ '^[a-z][a-z0-9_]*$'),   -- e.g. license, context_length
    -- The claimed value as JSON. "Unknown" is represented by having NO claim, never by a JSON null.
    value             jsonb       NOT NULL CHECK (jsonb_typeof(value) <> 'null'),
    source_id         uuid        NOT NULL REFERENCES sources (id),
    source_record_id  uuid        NOT NULL REFERENCES source_records (id),
    source_path       text        NOT NULL,   -- where in the payload, e.g. '$.cardData.license'
    observed_at       timestamptz NOT NULL,
    superseded_at     timestamptz,            -- NULL = current claim
    CONSTRAINT ck_field_claims_one_subject
        CHECK (num_nonnulls(organization_id, provider_id, model_id, model_variant_id, endpoint_id) = 1),
    CONSTRAINT ck_field_claims_subject_matches_type CHECK (
           (subject_type = 'organization'  AND organization_id  IS NOT NULL)
        OR (subject_type = 'provider'      AND provider_id      IS NOT NULL)
        OR (subject_type = 'model'         AND model_id         IS NOT NULL)
        OR (subject_type = 'model_variant' AND model_variant_id IS NOT NULL)
        OR (subject_type = 'endpoint'      AND endpoint_id      IS NOT NULL)),
    CONSTRAINT ck_field_claims_time_order
        CHECK (superseded_at IS NULL OR superseded_at >= observed_at)
);
-- At most ONE current claim per (entity, field, source, location in payload).
CREATE UNIQUE INDEX ux_field_claims_current ON field_claims (
    subject_type,
    (COALESCE(organization_id, provider_id, model_id, model_variant_id, endpoint_id)),
    field_key, source_id, source_path)
    WHERE superseded_at IS NULL;
CREATE INDEX ix_field_claims_model   ON field_claims (model_id)         WHERE model_id IS NOT NULL;
CREATE INDEX ix_field_claims_variant ON field_claims (model_variant_id) WHERE model_variant_id IS NOT NULL;
CREATE INDEX ix_field_claims_record  ON field_claims (source_record_id);

-- Disagreements between CURRENT claims (from different sources, or different places in one source).
CREATE VIEW field_conflicts_v AS
SELECT subject_type,
       COALESCE(organization_id, provider_id, model_id, model_variant_id, endpoint_id) AS subject_id,
       field_key,
       count(DISTINCT value) AS distinct_values,
       jsonb_agg(jsonb_build_object(
                   'source_id', source_id,
                   'source_path', source_path,
                   'value', value,
                   'observed_at', observed_at)
                 ORDER BY source_id, source_path) AS claims
FROM field_claims
WHERE superseded_at IS NULL
GROUP BY subject_type, COALESCE(organization_id, provider_id, model_id, model_variant_id, endpoint_id), field_key
HAVING count(DISTINCT value) > 1;

CREATE TABLE identity_match_candidates (
    id              uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    -- Stored in a fixed order (a < b) so the same pair can never be listed twice.
    model_a_id      uuid        NOT NULL REFERENCES models (id),
    model_b_id      uuid        NOT NULL REFERENCES models (id),
    reason          text        NOT NULL CHECK (reason IN (
                      'exact_slug_with_conflict', 'similar_name_same_creator',
                      'conflicting_explicit_reference', 'other')),
    evidence        jsonb       NOT NULL CHECK (jsonb_typeof(evidence) = 'object'),
    status          text        NOT NULL DEFAULT 'pending' CHECK (status IN ('pending', 'confirmed', 'rejected')),
    decided_at      timestamptz,
    decided_by      text,
    decision_note   text,
    created_at      timestamptz NOT NULL DEFAULT now(),
    updated_at      timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT ck_candidates_ordered_pair CHECK (model_a_id < model_b_id),
    CONSTRAINT ck_candidates_decision_fields
        CHECK ((status = 'pending') = (decided_at IS NULL) AND (status = 'pending') = (decided_by IS NULL)),
    -- A rejected pair is remembered, so it is never suggested again.
    CONSTRAINT ux_candidates_pair UNIQUE (model_a_id, model_b_id)
);
CREATE INDEX ix_candidates_status ON identity_match_candidates (status);
CREATE TRIGGER trg_candidates_updated_at BEFORE UPDATE ON identity_match_candidates
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

CREATE TABLE model_merge_log (
    id                 uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    survivor_model_id  uuid        NOT NULL REFERENCES models (id),
    merged_model_id    uuid        NOT NULL REFERENCES models (id),
    candidate_id       uuid        REFERENCES identity_match_candidates (id),
    merged_at          timestamptz NOT NULL DEFAULT now(),
    merged_by          text        NOT NULL,
    repointed          jsonb       NOT NULL CHECK (jsonb_typeof(repointed) = 'object'),   -- counts per table
    CONSTRAINT ck_merge_log_distinct CHECK (survivor_model_id <> merged_model_id)
);
