-- One row per triage call, so answers can be rated and accuracy measured over time.
CREATE TABLE triage_runs (
    id                UUID PRIMARY KEY,
    incident_id       UUID         NOT NULL REFERENCES incidents (id) ON DELETE CASCADE,
    service           VARCHAR(100),                 -- snapshot at triage time, for per-service accuracy
    likely_root_cause TEXT         NOT NULL,
    confidence        VARCHAR(20)  NOT NULL,
    insufficient_data BOOLEAN      NOT NULL,
    verdict           VARCHAR(20),                  -- CORRECT | PARTIAL | INCORRECT, set by the engineer
    feedback_comment  VARCHAR(1000),
    root_cause_overlap DOUBLE PRECISION,            -- token overlap with the real root cause, set on resolution
    created_at        TIMESTAMPTZ  NOT NULL,
    feedback_at       TIMESTAMPTZ
);
CREATE INDEX idx_triage_runs_incident ON triage_runs (incident_id, created_at DESC);
