DO $$
BEGIN
    IF EXISTS (
        SELECT 1
        FROM information_schema.tables
        WHERE table_schema = 'public'
          AND table_name = 'studio_jobs'
    ) THEN
        ALTER TABLE studio_jobs DROP CONSTRAINT IF EXISTS studio_jobs_status_check;

        ALTER TABLE studio_jobs
            ADD CONSTRAINT studio_jobs_status_check
            CHECK (status IN ('PENDING', 'PROCESSING', 'COMPLETED', 'FAILED', 'CANCELLED'));
    END IF;
END $$;
