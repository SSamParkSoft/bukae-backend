-- Additive, nullable enrichment. Existing rows remain visible with no snapshot; no paid backfill.
BEGIN;
ALTER TABLE public.reference_analyses ADD COLUMN IF NOT EXISTS source_metadata jsonb;
COMMENT ON COLUMN public.reference_analyses.source_metadata IS
    'Bounded reference-source-metadata.v1 provider snapshot; separate from canonical analysis result.';
COMMIT;
