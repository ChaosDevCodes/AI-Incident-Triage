-- Keyword (full-text) side of hybrid retrieval. Embeddings blur exact identifiers such as error codes, class names
-- and hostnames; a lexical index finds them exactly. 'simple' = no stemming or stop words, so identifiers stay intact.
-- GENERATED ... STORED keeps the column in step with content, so Spring AI's inserts need no change.
ALTER TABLE vector_store
    ADD COLUMN content_tsv tsvector GENERATED ALWAYS AS (to_tsvector('simple', coalesce(content, ''))) STORED;
CREATE INDEX idx_vector_store_content_tsv ON vector_store USING gin (content_tsv);
