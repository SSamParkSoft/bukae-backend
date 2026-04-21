-- ======================================================
-- Remove legacy reference-selection flow
-- benchmark 완료 후 category selection으로 바로 진입하는 현재 플로우에 맞춘다.
-- ======================================================

UPDATE projects
SET status = 'INTAKE_READY'
WHERE status = 'REFERENCE_SELECTION_READY';

UPDATE projects
SET current_step = 'CATEGORY_SELECTION'
WHERE current_step = 'REFERENCE_SELECTION';

UPDATE project_views
SET status = 'INTAKE_READY'
WHERE status = 'REFERENCE_SELECTION_READY';

UPDATE project_views
SET current_step = 'CATEGORY_SELECTION'
WHERE current_step = 'REFERENCE_SELECTION';

UPDATE project_events
SET event_type = 'CATEGORY_SELECTED'
WHERE event_type = 'REFERENCE_SELECTION_SUBMITTED';

DROP TABLE IF EXISTS reference_selections;

ALTER TABLE projects
DROP CONSTRAINT IF EXISTS projects_status_check;

ALTER TABLE projects
ADD CONSTRAINT projects_status_check CHECK (
    status IN (
        'CREATED',
        'BENCHMARK_SUBMITTED',
        'BENCHMARK_ANALYZING',
        'BENCHMARK_READY',
        'INTAKE_READY',
        'PLANNING_READY',
        'PLANNING_IN_PROGRESS',
        'BRIEF_REVIEW_READY',
        'BRIEF_APPROVED',
        'GENERATION_IN_PROGRESS',
        'COMPLETED',
        'FAILED',
        'CANCELLED'
    )
);
