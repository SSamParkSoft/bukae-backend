-- Forward-only reference analysis title nullability migration.
ALTER TABLE public.reference_analyses
    ALTER COLUMN title DROP NOT NULL;
