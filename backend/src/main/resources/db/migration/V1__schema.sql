-- EMBEDDING - schema iniziale
-- pgvector e' la fonte di verita' dei vettori. Le credenziali NON sono vettori:
-- le password stanno in app_user come hash BCrypt, mai in colonne vector.

CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE app_user (
    id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    username      text        NOT NULL UNIQUE,
    password_hash text        NOT NULL,
    role          text        NOT NULL CHECK (role IN ('ADMIN', 'USER')),
    enabled       boolean     NOT NULL DEFAULT true,
    created_at    timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE document (
    id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    owner_id     uuid        NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    filename     text        NOT NULL,
    content_type text        NOT NULL,
    size_bytes   bigint      NOT NULL,
    sha256       char(64)    NOT NULL,
    status       text        NOT NULL CHECK (status IN ('STAGED', 'PROCESSING', 'READY', 'FAILED')),
    error        text,
    page_count   integer,
    chunk_count  integer     NOT NULL DEFAULT 0,
    token_count  integer     NOT NULL DEFAULT 0,
    storage_path text        NOT NULL,
    created_at   timestamptz NOT NULL DEFAULT now(),
    updated_at   timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT document_owner_sha UNIQUE (owner_id, sha256)
);
CREATE INDEX document_owner_idx ON document (owner_id, created_at DESC);

-- 1536 = dimensioni di text-embedding-3-small. Il tipo vector e' indicizzabile fino a 2000 dimensioni.
CREATE TABLE document_chunk (
    id                uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    document_id       uuid         NOT NULL REFERENCES document (id) ON DELETE CASCADE,
    owner_id          uuid         NOT NULL,
    chunk_index       integer      NOT NULL,
    section           text,
    page              integer,
    content           text         NOT NULL,
    token_count       integer      NOT NULL,
    embedding         vector(1536) NOT NULL,
    embedding_model   text         NOT NULL,
    embedding_version integer      NOT NULL DEFAULT 1,
    created_at        timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT chunk_document_idx UNIQUE (document_id, chunk_index)
);
CREATE INDEX document_chunk_owner_idx ON document_chunk (owner_id);
CREATE INDEX document_chunk_embedding_hnsw
    ON document_chunk USING hnsw (embedding vector_cosine_ops) WITH (m = 16, ef_construction = 64);

CREATE TABLE ingestion_job (
    id               uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    document_id      uuid        NOT NULL REFERENCES document (id) ON DELETE CASCADE,
    phase            text        NOT NULL,
    started_at       timestamptz NOT NULL DEFAULT now(),
    finished_at      timestamptz,
    duration_ms      bigint,
    embedding_tokens integer,
    error            text
);

CREATE TABLE chat_session (
    id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    owner_id   uuid        NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    title      text        NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX chat_session_owner_idx ON chat_session (owner_id, created_at DESC);

CREATE TABLE chat_message (
    id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    session_id uuid        NOT NULL REFERENCES chat_session (id) ON DELETE CASCADE,
    role       text        NOT NULL CHECK (role IN ('USER', 'ASSISTANT')),
    content    text        NOT NULL,
    card       jsonb,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX chat_message_session_idx ON chat_message (session_id, created_at);

CREATE TABLE tool_call_log (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    owner_id    uuid        NOT NULL,
    tool        text        NOT NULL,
    args        text,
    result_size integer,
    duration_ms bigint,
    created_at  timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE usage_log (
    id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    owner_id   uuid        NOT NULL,
    kind       text        NOT NULL,
    model      text        NOT NULL,
    tokens_in  integer     NOT NULL DEFAULT 0,
    tokens_out integer     NOT NULL DEFAULT 0,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX usage_log_owner_idx ON usage_log (owner_id, created_at DESC);

CREATE TABLE app_setting (
    key   text PRIMARY KEY,
    value text NOT NULL
);
INSERT INTO app_setting (key, value) VALUES ('vector.active', 'pgvector'), ('vector.qdrant.dual_write', 'false');

-- Tabella usata solo dal benchmark (vettori sintetici), separata dai dati reali.
CREATE TABLE bench_vector (
    id        bigserial PRIMARY KEY,
    embedding vector(1536) NOT NULL
);
