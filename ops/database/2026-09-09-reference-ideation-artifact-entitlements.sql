-- Apply before deploying the ideation artifact unlock backend.
-- Existing rows remain locked; no analysis result or credit data is changed.
BEGIN;
SET LOCAL lock_timeout = '5s';
ALTER TABLE public.common_reference_analyses
  ADD COLUMN IF NOT EXISTS prompt_unlocked_at timestamp NULL,
  ADD COLUMN IF NOT EXISTS report_unlocked_at timestamp NULL;
COMMIT;
