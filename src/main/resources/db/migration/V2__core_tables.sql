-- Relational source of truth for incidents and runbooks.
CREATE TABLE incidents (
    id              UUID PRIMARY KEY,
    service         VARCHAR(100)  NOT NULL,
    severity        VARCHAR(20)   NOT NULL,
    title           VARCHAR(300)  NOT NULL,
    log_text        TEXT,
    stack_trace     TEXT,
    normalized_text TEXT          NOT NULL,   -- noise-stripped text that gets embedded
    status          VARCHAR(20)   NOT NULL,   -- OPEN | RESOLVED
    root_cause      TEXT,                     -- filled in by POST /resolution
    resolution_fix  TEXT,
    created_at      TIMESTAMPTZ   NOT NULL,
    resolved_at     TIMESTAMPTZ
);
CREATE INDEX idx_incidents_service  ON incidents (service);
CREATE INDEX idx_incidents_severity ON incidents (severity);
CREATE INDEX idx_incidents_status   ON incidents (status);

CREATE TABLE runbooks (
    id         UUID PRIMARY KEY,
    title      VARCHAR(300) NOT NULL,
    filename   VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ  NOT NULL
);

-- Search index used by Spring AI's PgVectorStore (same column names it expects).
-- One row per incident or per runbook chunk; metadata says which (type, refId).
-- vector(768) must match the embedding model's output size (nomic-embed-text = 768).
CREATE TABLE vector_store (
    id        UUID PRIMARY KEY,
    content   TEXT,
    metadata  JSON,
    embedding vector(768)
);
-- HNSW = approximate nearest-neighbour graph index; cosine ops match our distance metric.
CREATE INDEX idx_vector_store_embedding ON vector_store USING hnsw (embedding vector_cosine_ops);
