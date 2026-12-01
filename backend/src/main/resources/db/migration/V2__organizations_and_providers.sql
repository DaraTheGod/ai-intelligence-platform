-- =============================================================================
-- V2: Organizations and providers
-- -----------------------------------------------------------------------------
-- organizations : companies/groups. An organization can CREATE models (e.g. Qwen team),
--                 PROVIDE them as a service, or both. Kept separate from providers so
--                 "who made it" and "who serves it" are never confused.
-- providers     : services that run models (e.g. upstream providers seen via OpenRouter;
--                 later direct provider APIs, your own Ollama/vLLM servers).
-- Slugs are our own stable, lowercase identifiers. The sources' own spellings are kept
-- in external_ids (V4), so nothing the source said is lost.
-- =============================================================================

CREATE TABLE organizations (
    id            uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    slug          text        NOT NULL UNIQUE
                    CHECK (slug = lower(slug) AND slug ~ '^[a-z0-9][a-z0-9._-]*$'),
    display_name  text,                  -- NULL when no source states the name
    website_url   text,
    created_at    timestamptz NOT NULL DEFAULT now(),
    updated_at    timestamptz NOT NULL DEFAULT now()
);
CREATE TRIGGER trg_organizations_updated_at BEFORE UPDATE ON organizations
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

CREATE TABLE providers (
    id                    uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    slug                  text        NOT NULL UNIQUE
                            CHECK (slug = lower(slug) AND slug ~ '^[a-z0-9][a-z0-9._-]*$'),
    display_name          text        NOT NULL,
    organization_id       uuid        REFERENCES organizations (id),   -- optional link to the company
    provider_type         text        NOT NULL DEFAULT 'unknown' CHECK (provider_type IN
                            ('hosted_api', 'aggregator', 'local_runtime', 'self_hosted', 'unknown')),
    privacy_policy_url    text,
    terms_of_service_url  text,
    status_page_url       text,
    headquarters          text,      -- as reported by the source (OpenRouter: country code), not validated
    datacenters           jsonb      CHECK (datacenters IS NULL OR jsonb_typeof(datacenters) = 'array'),
    -- 'not_seen' = missing from the latest successful sync. Rows are never deleted.
    listing_status        text        NOT NULL DEFAULT 'listed' CHECK (listing_status IN ('listed', 'not_seen')),
    last_seen_at          timestamptz,
    created_at            timestamptz NOT NULL DEFAULT now(),
    updated_at            timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ix_providers_organization ON providers (organization_id);
CREATE TRIGGER trg_providers_updated_at BEFORE UPDATE ON providers
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();
