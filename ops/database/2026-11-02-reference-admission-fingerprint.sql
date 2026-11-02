-- Additive rollout: deploy before binaries that persist durable admission identity.
-- NULL preserves historical key-only replay. Never backfill from editable title/memo/categories.
ALTER TABLE reference_analyses
    ADD COLUMN IF NOT EXISTS admission_fingerprint varchar(67);
