-- Idempotency key for incidents opened by a tool (e.g. the Alertmanager fingerprint), so a redelivered webhook
-- does not create a second incident. NULL for incidents entered by hand. The partial unique index also makes the
-- check safe under concurrent deliveries.
ALTER TABLE incidents ADD COLUMN source_ref VARCHAR(200);
CREATE UNIQUE INDEX idx_incidents_source_ref ON incidents (source_ref) WHERE source_ref IS NOT NULL;
