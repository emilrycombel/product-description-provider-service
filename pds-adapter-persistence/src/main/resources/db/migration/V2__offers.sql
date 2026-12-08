-- Allegro offers sent for audit and optimization hints.
CREATE TABLE offer_version (
    id                  uuid PRIMARY KEY,
    offer_id            text NOT NULL,
    version             int  NOT NULL,
    content_hash        text NOT NULL,
    title               text NOT NULL,
    content             jsonb NOT NULL,
    models              jsonb NOT NULL,
    forced              boolean NOT NULL,
    created_at          timestamptz NOT NULL,
    audit_job_id        uuid,
    optimization_job_id uuid,
    audit               jsonb,
    optimization        jsonb,
    UNIQUE (offer_id, version)
);
CREATE INDEX offer_version_created ON offer_version (created_at DESC);

-- Inline offer images, stored once per content.
CREATE TABLE offer_image (
    sha256      text PRIMARY KEY,
    media_type  text NOT NULL,
    bytes       bytea NOT NULL
);
