-- Aggregate-only, read-only pre-candidate gate. It emits no business IDs.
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
UNION ALL
SELECT 'credit_events', COUNT(*)::text
FROM public.credit_events
WHERE status IN ('RESERVED', 'PARTIALLY_SETTLED')
ORDER BY gate;
