-- Forward-only history metadata schema. Production execution requires separate approval.
BEGIN;

SET LOCAL lock_timeout = '5s';

ALTER TABLE public.projects
    ADD COLUMN IF NOT EXISTS memo text;

ALTER TABLE public.common_reference_analyses
    ADD COLUMN IF NOT EXISTS memo text,
    ADD COLUMN IF NOT EXISTS categories_customized boolean NOT NULL DEFAULT false;

CREATE TABLE IF NOT EXISTS public.project_reference_categories (
    project_id uuid NOT NULL REFERENCES public.projects(project_id) ON DELETE CASCADE,
    category_id uuid NOT NULL REFERENCES public.reference_categories(category_id) ON DELETE CASCADE,
    PRIMARY KEY (project_id, category_id)
);

CREATE TABLE IF NOT EXISTS public.common_reference_analysis_categories (
    common_analysis_id uuid NOT NULL REFERENCES public.common_reference_analyses(common_analysis_id) ON DELETE CASCADE,
    category_id uuid NOT NULL REFERENCES public.reference_categories(category_id) ON DELETE CASCADE,
    PRIMARY KEY (common_analysis_id, category_id)
);

COMMIT;
