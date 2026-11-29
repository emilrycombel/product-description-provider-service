-- Product Description Service: baseline schema (PostgreSQL 19).
CREATE EXTENSION IF NOT EXISTS pg_trgm;

CREATE TABLE product (
    external_id   text PRIMARY KEY,
    created_at    timestamptz NOT NULL
);

CREATE TABLE source_bundle (
    id            uuid PRIMARY KEY,
    external_id   text NOT NULL REFERENCES product,
    request_hash  text NOT NULL,
    payload       jsonb NOT NULL,
    received_at   timestamptz NOT NULL
);
CREATE INDEX source_bundle_product ON source_bundle (external_id);

-- No foreign key to the parent: dumps arrive in any order and parents may be missing.
CREATE TABLE allegro_category (
    id            text PRIMARY KEY,
    parent_id     text,
    name          text NOT NULL,
    path          text NOT NULL,
    leaf          boolean NOT NULL,
    retired       boolean NOT NULL DEFAULT false,
    imported_at   timestamptz NOT NULL
);
CREATE INDEX allegro_category_parent ON allegro_category (parent_id);
CREATE INDEX allegro_category_path_trgm ON allegro_category USING gin (lower(path) gin_trgm_ops);

CREATE TABLE category_variant_keys (
    category_id   text PRIMARY KEY REFERENCES allegro_category,
    keys          text[] NOT NULL
);

CREATE TABLE category_memory (
    identity_key  text PRIMARY KEY,
    category_id   text NOT NULL REFERENCES allegro_category,
    updated_at    timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE structured_data (
    id               uuid PRIMARY KEY,
    external_id      text NOT NULL REFERENCES product,
    version          int  NOT NULL,
    source_bundle_id uuid NOT NULL REFERENCES source_bundle,
    category_id      text REFERENCES allegro_category,
    facts            jsonb NOT NULL,
    conflicts        jsonb NOT NULL,
    images           jsonb NOT NULL,
    warnings         jsonb NOT NULL,
    models           jsonb NOT NULL,
    content_hash     text NOT NULL,
    created_at       timestamptz NOT NULL,
    UNIQUE (external_id, version)
);

CREATE TABLE gallery_url (
    external_id   text NOT NULL REFERENCES product,
    image_id      text NOT NULL,
    url           text NOT NULL,
    PRIMARY KEY (external_id, image_id)
);

CREATE TABLE prompt (
    id            uuid PRIMARY KEY,
    name          text NOT NULL UNIQUE,
    stage         text NOT NULL,
    is_default    boolean NOT NULL DEFAULT false
);
CREATE UNIQUE INDEX prompt_one_default_per_stage ON prompt (stage) WHERE is_default;

CREATE TABLE prompt_version (
    id            uuid PRIMARY KEY,
    prompt_id     uuid NOT NULL REFERENCES prompt,
    version       int  NOT NULL,
    body          text NOT NULL,
    created_at    timestamptz NOT NULL,
    UNIQUE (prompt_id, version)
);

CREATE TABLE category_prompt (
    category_id   text PRIMARY KEY REFERENCES allegro_category,
    prompt_id     uuid NOT NULL REFERENCES prompt
);

CREATE TABLE collection_template (
    id                    uuid PRIMARY KEY,
    fingerprint           text NOT NULL,
    version               int  NOT NULL,
    category_id           text NOT NULL REFERENCES allegro_category,
    prompt_version_id     uuid NOT NULL REFERENCES prompt_version,
    title_template        text NOT NULL,
    sections              jsonb NOT NULL,
    gpsr                  jsonb NOT NULL,
    placeholder_keys      text[] NOT NULL,
    source_description_id uuid NOT NULL,
    retired               boolean NOT NULL DEFAULT false,
    created_at            timestamptz NOT NULL,
    UNIQUE (fingerprint, version)
);

CREATE TABLE description (
    id                      uuid PRIMARY KEY,
    external_id             text NOT NULL REFERENCES product,
    version                 int  NOT NULL,
    language                text NOT NULL,
    structured_data_id      uuid NOT NULL REFERENCES structured_data,
    structured_data_version int  NOT NULL,
    structured_data_hash    text NOT NULL,
    prompt_version_id       uuid NOT NULL REFERENCES prompt_version,
    prompt_label            text NOT NULL,
    template_id             uuid REFERENCES collection_template,
    title                   text NOT NULL CHECK (char_length(title) BETWEEN 12 AND 75),
    sections                jsonb NOT NULL,
    gpsr                    jsonb NOT NULL,
    warnings                jsonb NOT NULL,
    generation              jsonb NOT NULL,
    created_at              timestamptz NOT NULL,
    UNIQUE (external_id, version)
);

CREATE TABLE llm_endpoint (
    name            text PRIMARY KEY,
    provider        text NOT NULL,
    base_url        text NOT NULL,
    api_key_enc     bytea,
    extra_headers   jsonb NOT NULL,
    timeout_ms      bigint NOT NULL,
    max_concurrency int  NOT NULL,
    version         int  NOT NULL
);

CREATE TABLE llm_model (
    name            text PRIMARY KEY,
    endpoint_name   text NOT NULL REFERENCES llm_endpoint ON UPDATE CASCADE,
    remote_model_id text NOT NULL,
    params          jsonb NOT NULL,
    capabilities    text[] NOT NULL,
    version         int  NOT NULL
);

CREATE TABLE llm_stage_default (
    stage           text PRIMARY KEY,
    model_name      text NOT NULL REFERENCES llm_model ON UPDATE CASCADE
);

CREATE TABLE job (
    id            uuid PRIMARY KEY,
    type          text NOT NULL,
    external_id   text,
    request_hash  text NOT NULL,
    status        text NOT NULL,
    request       jsonb NOT NULL,
    result_ref    text,
    error         jsonb,
    attempts      int  NOT NULL DEFAULT 0,
    run_after     timestamptz NOT NULL,
    started_at    timestamptz,
    created_at    timestamptz NOT NULL,
    finished_at   timestamptz
);
-- At most one active job per product (or per product-less type, e.g. category import) and type.
CREATE UNIQUE INDEX job_one_active ON job (COALESCE(external_id, ''), type)
    WHERE status IN ('QUEUED', 'RUNNING');
CREATE INDEX job_due ON job (run_after) WHERE status = 'QUEUED';
CREATE INDEX job_lookup ON job (external_id, type, request_hash);
