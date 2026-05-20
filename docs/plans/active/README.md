# Active Plans

진행 중인 계획을 이 디렉터리에 둔다.

## Current Inventory

Last updated: 2026-05-20

| Plan | Status | Next action |
| --- | --- | --- |
| `2026-05-20-user-flow-reliability-remediation-plan.md` | Active - P0/P1 code guards implemented locally, operational hardening remains | Deploy backend then AI, recover known stuck project, add source-auth/progress/observability hardening |
| `2026-05-19-api-memory-safe-deployment-plan.md` | Active - Phase 1~3 implemented locally, deployment verification pending | Deploy once, verify Docker memory limits/JVM heap/OOM status, observe 24~48h before blue/green decision |
| `2026-05-19-admin-swagger-access-plan.md` | Active - implementation present, production verification remains | Verify OpenAPI surface, confirm anonymous/non-admin/admin behavior in production, then move to completed |
| `2026-05-19-benchmark-scene-transcript-api-plan.md` | Active - backend/AI implementation present, API production verification remains | Verify authenticated production endpoint and frontend handoff, then move to completed |

## Active Plan Hygiene

- Keep only work that still needs implementation, deployment, or production verification here.
- When a plan is implemented and verified in production, move it out of `active`.
- If a plan remains active after code implementation, add a `Remaining Active Work` section with
  concrete operational tasks.
