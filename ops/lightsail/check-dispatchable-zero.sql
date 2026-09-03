-- Aggregate-only, read-only pre-candidate gate for work a fresh Temporal runtime could consume.
-- Credit reservations are intentionally outside this migration gate: the user accepted their
-- preservation without settlement, and they are not a Temporal dispatch source.
SELECT 'project_workflow_outbox' AS gate, COUNT(*)::text AS blocked_count
FROM public.project_workflow_outbox
WHERE status IN ('PENDING', 'FAILED', 'DISPATCHING')
UNION ALL
SELECT 'reference_analysis_dispatches', COUNT(*)::text
FROM public.reference_analysis_dispatches
WHERE status IN ('PENDING', 'FAILED', 'DISPATCHING')
UNION ALL
SELECT 'common_reference_analysis_dispatches', COUNT(*)::text
FROM public.common_reference_analysis_dispatches
WHERE status IN ('PENDING', 'FAILED', 'DISPATCHING')
UNION ALL
SELECT 'reference_guide_generation_operations', COUNT(*)::text
FROM public.reference_guide_generation_operations
WHERE status IN ('ADMISSION_PENDING', 'WORKFLOW_STARTED', 'GENERATION_ENQUEUED', 'START_RECOVERY_REQUIRED')
ORDER BY gate;
