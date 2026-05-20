# Active Plans

진행 중인 계획을 이 디렉터리에 둔다.

## Current Inventory

Last updated: 2026-05-20

| Plan | Status | Next action |
| --- | --- | --- |
| `2026-05-20-user-flow-reliability-remediation-plan.md` | Active - P0 recovered/deployed, operational hardening remains | Observe production, add source-auth/progress/observability hardening, then close after stability window |
| `2026-05-19-api-memory-safe-deployment-plan.md` | Active - Phase 1~3 deployed and verified, observation window remains | Observe API memory/JVM/OOM/latency for 24~48h before blue/green decision |
| `2026-05-19-admin-swagger-access-plan.md` | Active - production protection returns 401, admin/non-admin verification remains | Verify OpenAPI surface and admin/non-admin behavior in production, then move to completed |
| `2026-05-19-benchmark-scene-transcript-api-plan.md` | Active - production route is protected, authenticated payload verification remains | Verify authenticated production endpoint with a real completed project and frontend handoff, then move to completed |

## Active Plan Hygiene

- Keep only work that still needs implementation, deployment, or production verification here.
- When a plan is implemented and verified in production, move it out of `active`.
- If a plan remains active after code implementation, add a `Remaining Active Work` section with
  concrete operational tasks.
