ALTER TABLE planning_views
    ADD COLUMN IF NOT EXISTS planning_artifacts JSONB;
