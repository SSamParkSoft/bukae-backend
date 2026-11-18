# Docs Index

이 파일은 `bukae-backend` 문서의 canonical map이다. 새 문서를 추가하거나 기준 문서를 바꾸면 이 파일을 먼저 갱신한다.

## Architecture

- `architecture/system-overview.md`
- `architecture/ai-backend-contracts.md`
- `architecture/workflow-lifecycle.md`
- `architecture/project-backend-structure.md`
- `architecture/naming-conventions.md`

## Harness

- `harness/runtime-contract.md`
- `harness/frontend-dto-alignment.md`
- `harness/fixture-strategy.md`
- `harness/scenario-matrix.md`
- `harness/observability-spec.md`
- `harness/edit-revision-loop.md`

## Product

- `api/unlimited-plan.md` — Beta 체험·Pro 권한·이용 기록·환불·요금제 조회 계약
- `api/reference-ideation-artifact-use.md` — 신규 기획 프롬프트/PDF 이용 기록·요청/응답·오류 계약
- `product/glossary.md`
- `product/fixed-input-schema.md`
- `product/slot-interview-spec.md`
- `product/category-question-matrix.md`
- `product/planning-exit-criteria.md`
- `product/fallback-strategy.md`
- `product/planning-flow.md`
- `product/planning-pt2-api.md`
- `product/generation-flow.md`
- `product/frontend-api-contract.md`
- `product/failure-surfaces.md`

## Quality

- `quality/quality-score.md`
- `quality/planning-eval-rubric.md`
- `quality/generation-eval-rubric.md`
- `quality/review-checklists.md`
- `quality/test-structure.md`

## Operations

- `operations/open-items.md`
- `operations/mcp-oauth.md` — MCP 인증 설정·개별 client 준비·중지 절차
- `operations/auth-state.md` — 일반 JWT 인증의 Redis 상태 반영·복구·활성화 조건
- `operations/native-feedback.md` — 네이티브 피드백 스키마, Redis ACL, 활성화와 장애 대응

## Generated

- `generated/api-shapes.md`
- `generated/workflow-signals.md`

## References

- `references/harness-engineering.md`
- AI runtime orchestration rationale: `../bukae-ai/docs/architecture/runtime-orchestration-decisions.md`
