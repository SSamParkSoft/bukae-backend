ALTER TABLE benchmark_submissions
    ADD COLUMN IF NOT EXISTS progress_detail jsonb,
    ADD COLUMN IF NOT EXISTS failure_category varchar(100),
    ADD COLUMN IF NOT EXISTS failure_summary text;
