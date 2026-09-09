# Reference ideation artifact unlock

Frontend integration contract. Prompt composition and PDF rendering remain client-side; this API only purchases and persists the corresponding entitlement. It does not generate, upload, or return a prompt/PDF file.

## Endpoint and request

```http
POST /api/v1/reference-ideations/{referenceIdeationId}/artifacts/unlock
Content-Type: application/json
Idempotency-Key: <request key>
```

Use the existing authenticated API session. `referenceIdeationId` is the canonical UUID of the owned ideation, not a source analysis ID or an individual idea ID.

```json
{"artifactType":"PROMPT"}
```

`artifactType` is required and exactly `PROMPT` or `REPORT` (`REPORT` means PDF). Additional request fields are rejected. `Idempotency-Key` is required, nonblank, and at most 128 characters after trimming, matching individual-analysis unlock. Retry a failed/uncertain request with the same key; use different keys for distinct ideations/artifact types.

## Success response — HTTP 200

```json
{
  "referenceIdeationId": "33333333-3333-4333-8333-333333333333",
  "artifactType": "PROMPT",
  "unlocked": true,
  "chargedNow": true,
  "chargedCredits": 200,
  "remainingBalance": 2800,
  "promptUnlocked": true,
  "reportUnlocked": false,
  "idempotentReplay": false
}
```

All keys are required. IDs are UUID strings; `artifactType` is the request enum; flags are booleans; credit amounts are integer credit units. There is no generated content field or separate generation endpoint.

Pricing uses the same `CreditCostPolicy` as individual analysis: default PROMPT **200**, REPORT **100** credits, subject to the existing server configuration. Each entitlement is purchased once per ideation, independently of the other. Purchasing an individual source's prompt/report does not unlock the ideation, and vice versa.

For an already unlocked artifact (same or fresh valid key), the response remains 200 with `unlocked: true`, `chargedNow: false`, `chargedCredits: 0`, `idempotentReplay: true`. Flags and balance reflect the current stored state; this is not a byte-for-byte replay of the original response. An existing key bound to another user, artifact, ideation, or conflicting ledger request is rejected before this free-return branch.

The account fence, owned ideation row lock, credit-key lock, credit reserve/settle and entitlement update execute in one transaction. Failed charging does not grant an entitlement. Ledger reference identity includes the ideation ID and artifact type in the separate `reference-ideation-artifact:v1` namespace, so it cannot reuse individual-analysis charges.

## Detail response additions

`GET /api/v1/reference-ideations/{referenceIdeationId}` retains `schemaVersion: "reference-ideation-response.v1"` and adds required booleans:

```json
{
  "promptUnlocked": false,
  "reportUnlocked": false
}
```

These are additions to the existing response, not a complete response example. Since create and ideation history share this DTO, they also return both fields (including queued/failed responses). Existing rows start locked. The combined `GET /api/v1/history` card contract is unchanged; obtain entitlements from the ideation detail or unlock response.

## Errors

Use the existing API error envelope (`timestamp`, `status`, `code`, `error`, `message`, optionally `path`, `traceId`, `validationErrors`). Branch on `code`, not translated message text.

| HTTP | Code | Meaning |
| --- | --- | --- |
| 400 | `COMMON_IDEMPOTENCY_KEY_REQUIRED` | Missing `Idempotency-Key` header; existing shared-handler behavior, same as individual unlock |
| 400 | `C001` | Blank/overlength key, malformed UUID/JSON, missing/invalid artifact type, or unknown body fields |
| 401 | `A001` | Login required; expired/invalid credentials also follow existing authentication handling |
| 403 | `A003` | Account is not active / access denied by existing account fence |
| 404 | `REFERENCE_IDEATION_NOT_FOUND` | ID missing, owned by another user, or not a new ideation contract; foreign ownership is not disclosed |
| 404 | `U001` | Authenticated account no longer exists |
| 409 | `REFERENCE_IDEATION_RESULT_UNAVAILABLE` | Ideation is not completed or its stored result fails the canonical contract |
| 409 | `P004` | Credit idempotency key conflicts with another ledger request |
| 409 | `P003` | Existing credit state needs migration |
| 402 | `U003` | Insufficient spendable credits; entitlement remains locked |

Unexpected infrastructure errors use the existing 5xx envelope. Do not grant client-side access on an error or an uncertain response; retry with the original key.

## Fetching A/B full analysis

1. Read `sources[]` in the ideation detail, preserving its order.
2. For each `sources[i].referenceAnalysisId`, call `GET /api/v1/reference-analyses/{referenceAnalysisId}` with the same user's session.
3. Require `status: "COMPLETED"` and a non-null valid `result` before using either source for composition/rendering.

The IDs identify the exact individual analyses selected for the ideation. The individual endpoint checks owner and `reference_analysis.v3` contract, and returns the public result (summary, transcript, framework, scenes and evidence; private thumbnail storage identity is removed). It does not require purchasing the individual source's PROMPT/REPORT entitlement. Hidden-in-history is not deletion and does not by itself block owned detail access.

This is a live lookup, not an embedded snapshot: if a source was physically deleted or no longer passes its contract, it may return 404 or a FAILED response with `REFERENCE_ANALYSIS_VERSION_UNSUPPORTED` and `result: null`. Do not infer absent source content from ideation recommendations. Check source availability before offering the unlock purchase where practical, and handle later fetch failure without displaying a fabricated prompt/PDF.

## Rollout and verification assets

1. Apply `ops/database/2026-09-09-reference-ideation-artifact-entitlements.sql` before backend deployment. It adds two nullable timestamp columns without deleting/backfilling result or credit data, and can be rerun. This task does not apply it to production.
2. Update frontend strict schemas to accept the new flags in **detail/create/ideation history**, plus the new unlock response. During a frontend-first rollout, absent flags from the old backend may be temporarily treated as false. Do not expose the unlock action until the backend route is available.
3. Deploy backend, then enable/use the frontend actions. On rollback, revert backend behavior first and retain the nullable columns.

Executable schemas and examples: `api-server/src/test/resources/contracts/reference-ideation-public-v1/`. This public bundle revision adds entitlement fields and `artifact-unlock-*` schemas/fixtures; frontend must sync the exact inventory/checksums. AI/internal input/output contracts and result schema version are unchanged. No frontend files or AI files are changed by this backend task.
