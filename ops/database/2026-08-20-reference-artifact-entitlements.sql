BEGIN;
SET LOCAL lock_timeout = '5s';
ALTER TABLE public.reference_analyses
  ADD COLUMN IF NOT EXISTS prompt_unlocked_at timestamp NULL,
  ADD COLUMN IF NOT EXISTS report_unlocked_at timestamp NULL;
COMMIT;
