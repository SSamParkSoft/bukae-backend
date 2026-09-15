# Reference ideation artifact use

This endpoint records an authorized prompt copy or PDF download before the client performs the action. Prompt composition and PDF rendering remain client side; the endpoint does not generate or return either artifact.

## Endpoint

```http
POST /api/v1/reference-ideations/{commonAnalysisId}/artifacts/use
Content-Type: application/json
Idempotency-Key: <request key>
```

`commonAnalysisId` is the canonical UUID of the owned, completed ideation.

```json
{"artifactType":"PROMPT"}
```

`artifactType` is required and accepts exactly `PROMPT` or `REPORT`. Unknown request fields are rejected. `Idempotency-Key` is required, nonblank, and at most 128 characters after trimming. Retry an uncertain request with the same key.

## Success response

HTTP 200:

```json
{
  "commonAnalysisId": "33333333-3333-4333-8333-333333333333",
  "artifactType": "PROMPT",
  "allowed": true
}
```

The server validates the active account, ownership, completed canonical result, and Pro access before it records `PROMPT_COPY` or `PDF_DOWNLOAD`. Access is allowed for a current Pro subscription or a durable Pro grant attached to this ideation. A repeated action is idempotent; reusing a key for a different resource or action is a conflict.

## Result availability

Create, detail, and ideation history responses include:

```json
{
  "promptAvailable": false,
  "reportAvailable": false
}
```

Both fields are true only when the ideation is completed and the account currently has Pro access or the ideation has a durable Pro grant. The normal analysis body remains in the result response; gated prompt text is not exposed before the Pro check passes.

## Errors

The endpoint uses the standard API error envelope. Relevant codes include:

| HTTP | Code | Meaning |
| --- | --- | --- |
| 400 | `COMMON_IDEMPOTENCY_KEY_REQUIRED` | Missing `Idempotency-Key` header |
| 400 | `C001` | Blank or long key, malformed UUID or JSON, invalid artifact type, or unknown field |
| 401 | `A001` | Login required |
| 403 | `A003` | Account is inactive |
| 403 | `PLAN002` | Current Pro access or a durable resource grant is required |
| 404 | `REFERENCE_IDEATION_NOT_FOUND` | The ideation is missing, foreign-owned, or uses another contract |
| 409 | `REFERENCE_IDEATION_RESULT_UNAVAILABLE` | The ideation is incomplete or its stored result is invalid |
| 409 | `PLAN003` | Subscription payment recovery is pending |
| 409 | `PLAN004` | Idempotency or operation identity conflicts |

## Executable contract

The authoritative schemas, fixtures, inventory, and checksums are in `api-server/src/test/resources/contracts/reference-ideation-public-v1/`.

The current bundle digest is:

```text
8fb5391ae561baff37525f28a3be872207782cae7918513adc99b8848e8822f1
```

The internal AI result bundle is unchanged.
