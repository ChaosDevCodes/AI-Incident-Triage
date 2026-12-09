-- Real incident exports (raw logs) often carry no service or severity. They are set after the import, so the
-- columns must allow NULL. Indexes and filters keep working: a NULL simply never matches a filter value.
ALTER TABLE incidents ALTER COLUMN service  DROP NOT NULL;
ALTER TABLE incidents ALTER COLUMN severity DROP NOT NULL;
