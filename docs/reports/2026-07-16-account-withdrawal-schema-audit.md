# Account withdrawal schema audit (sanitized, read-only)

## Decision

**STOP.** The operator supplied two aggregate CSV exports from the target Supabase
database. No raw CSV, UUID, email, token, or user value is stored in this repository.
The core billing/account shape, observed statuses, and JSONB PII probe pass, but the
live project/user scope is broadly `NO_FK` and the current backend has no exact
project-child deletion plan or repository cleanup path.

Confidence: high for the aggregate export and local-code findings; medium for the
final deletion order because the project baseline is externally managed.

## Live evidence

### Core tables and key shape — PASS

The first export contains all 12 Task 1 core tables and the expected key types:

| table | expected key columns observed |
|---|---|
| `users` | `id uuid` |
| `projects` | `project_id uuid`, `user_id uuid` |
| `refresh_tokens` | `id bigint`, `user_id uuid` |
| `subscriptions` | `subscription_id uuid`, `user_id uuid` |
| `subscription_periods` | `subscription_period_id uuid`, `subscription_id uuid`, `user_id uuid` |
| `payment_transactions` | `payment_transaction_id uuid`, `user_id uuid`, `subscription_id uuid` |
| `top_up_purchases` | `purchase_id uuid`, `user_id uuid`, `qualifying_subscription_id uuid` |
| `user_credits` | `user_id uuid` |
| `credit_buckets` | `bucket_id uuid`, `user_id uuid` |
| `credit_events` | `event_id uuid`, `user_id uuid`, `reference_id uuid` |
| `credit_allocations` | `allocation_id uuid`, `user_id uuid`, `credit_event_id uuid`, `credit_bucket_id uuid` |
| `credit_history` | `id bigint`, `user_id uuid`, `reference_id uuid` |

`payment_transactions` also contains the previously approved read-model columns
`payment_origin`, `currency`, `receipt_url`, and `status_changed_at`.

### Status values — PASS for observed values

Observed non-rollup values are representable by the current Java enums:

- `users`: `ACTIVE` (68) → `UserStatus.ACTIVE`
- `projects`: `CREATED` (12), `INTAKE_READY` (230), `PLANNING_READY` (7),
  `PLANNING_IN_PROGRESS` (29), `BRIEF_APPROVED` (8), `COMPLETED` (118),
  `FAILED` (107) → `ProjectStatus`
- `credit_events`: `SETTLED` (5) → `CreditEventStatus.SETTLED`

`subscriptions`, `payment_transactions`, and `top_up_purchases` are empty in the
export, so their enum values are not exercised. `__TOTAL__` rows are aggregate keys,
not statuses.

### JSONB PII probe — PASS

The three requested surfaces all returned zero matches:

- `generated_artifacts.metadata`: 0
- `generation_views.artifact_manifest`: 0
- `project_workflow_outbox.payload`: 0

## FK coverage and STOP evidence

The second export is the robust one-grid scope query. It returned 43 scope rows; only
9 were FKs to `users`, and **34 were `NO_FK`**:

| table | NO_FK scope keys |
|---|---|
| `ai_observability_events` | `project_id`, `user_id` |
| `audit_events` | `project_id` |
| `benchmark_analyses` | `project_id` |
| `benchmark_analysis_views` | `project_id` |
| `benchmark_submissions` | `project_id` |
| `benchmark_transcript_unit_traces` | `project_id` |
| `brief_versions` | `project_id` |
| `brief_views` | `project_id` |
| `credit_history` | `user_id` |
| `generated_artifacts` | `generation_request_id`, `project_id` |
| `generation_requests` | `generation_request_id`, `project_id` |
| `generation_views` | `generation_request_id`, `project_id` |
| `intake_submissions` | `project_id` |
| `planning_messages` | `project_id` |
| `planning_sessions` | `project_id` |
| `planning_views` | `project_id` |
| `product_events` | `project_id`, `user_id` |
| `product_fact_sheets` | `project_id` |
| `project_command_reservations` | `project_id`, `user_id` |
| `project_events` | `project_id` |
| `project_runtime_callback_receipts` | `project_id` |
| `project_views` | `project_id`, `user_id` |
| `project_workflow_outbox` | `project_id` |
| `projects` | `project_id`, `user_id` |
| `reference_template_preparations` | `project_id` |
| `refresh_tokens` | `user_id` |

In particular, no live `projects.user_id → users.id` or child
`*.project_id → projects.project_id` constraint was returned. The local entity model
also uses scalar UUIDs without JPA relationships (`api-server/src/main/java/com/java/bukae/project/entity/*.java`),
and `ops/database/*.sql` contains no project-table FK DDL. This is sufficient for the
Task 1 STOP gate even though the project baseline is outside this repository.

### Billing and account FK rules to preserve

The first export recorded these live rules:

- `payment_transactions.user_id → users.id`: `RESTRICT`
- `payment_transactions.subscription_id → subscriptions.subscription_id`: `RESTRICT`
- `subscriptions.user_id → users.id`: `CASCADE`
- `subscription_periods.user_id → users.id`: `CASCADE`
- `subscription_periods.subscription_id → subscriptions.subscription_id`: `CASCADE`
- `top_up_purchases.user_id → users.id`: `CASCADE`
- `top_up_purchases.qualifying_subscription_id → subscriptions.subscription_id`: `NO ACTION`
- `credit_allocations.user_id → users.id`: `CASCADE`
- `credit_allocations.credit_event_id → credit_events.event_id`: `NO ACTION`
- `credit_allocations.credit_bucket_id → credit_buckets.bucket_id`: `NO ACTION`
- `credit_buckets.user_id`, `credit_events.user_id`, `user_credits.user_id`: `CASCADE`
- `user_roles.user_id → users.id`: `NO ACTION`

Withdrawal does not hard-delete `users`; therefore billing, refund, credit, and role
rows must not be removed as a side effect of the withdrawal mutation.

## Proposed data disposition (follow-up implementation, not executed)

> **Supersession (2026-07-17):** The provisional dispositions below are superseded
> by the user-approved final policy. `user_roles` is deleted in the locked withdrawal
> transaction; refresh-token hashes are revoked immediately and retained only until
> the existing `expires_at` cleanup; telemetry is retained only after identifiers and
> free-form payloads are scrubbed, with privacy/redaction state set where applicable.
> The original STOP evidence and read-only/no-implementation status remain unchanged.

| surface | disposition | rule |
|---|---|---|
| `users` | `ANONYMIZE` | set `WITHDRAWN`, replace email/name/profile identifiers, retain lifecycle timestamps; keep HMAC tombstone only |
| `projects` and project result tables | `DELETE` | delete only after storage cleanup and project-write/outbox fencing |
| `project_workflow_outbox` | `DELETE` | claim/fence first so withdrawn workflows cannot dispatch; delete in cleanup transaction |
| `project_events` / `project_views` | `DELETE` | project content cleanup; do not confuse with global audit events |
| `ai_observability_events` | `RETAIN + ANONYMIZE` | preserve operational aggregates only; scrub identifiers/free-form payloads and set applicable privacy/redaction state |
| `audit_events` | `RETAIN + ANONYMIZE` | preserve legal/security audit action and time only; scrub direct identifiers/free-form properties and set applicable privacy/redaction state |
| `product_events` | `RETAIN + ANONYMIZE` | preserve product aggregates only; scrub identifiers/free-form properties and set applicable privacy/redaction state |
| `payment_transactions`, `subscriptions`, `subscription_periods`, `top_up_purchases` | `RETAIN` | immutable billing/refund history; no withdrawal delete |
| `credit_events`, `credit_allocations`, `credit_buckets`, `credit_history` | `RETAIN` | financial ledger/audit; close spendable balance through the withdrawal transaction, never purge history |
| `user_credits` | `RETAIN` | set spendable balance to zero with an audit event; preserve row/version history |
| `refresh_tokens` | `REVOKE + RETAIN UNTIL EXPIRES` | revoke every family immediately; retain hash rows only until the existing `expires_at` cleanup removes them |
| `user_roles` | `DELETE` | delete all role rows in the locked withdrawal transaction; do not retain authorization rows |

## Safe cleanup boundary and proposed order

1. In a short DB transaction, lock the withdrawal cleanup row/user, recheck blockers,
   fence project writes and outbox dispatch, and claim the cleanup item.
2. Outside any DB transaction, delete both approved Supabase prefixes only:
   `users/{userId}/projects/{projectId}` and `projects/{projectId}`.
3. In a new DB transaction, delete project rows by `project_id` in dependency order:
   `project_workflow_outbox`, `project_runtime_callback_receipts`,
   `project_command_reservations`, `generation_views`, `generated_artifacts`,
   `benchmark_analysis_views`, `benchmark_transcript_unit_traces`,
   `planning_messages`, `planning_views`, `brief_views`, `benchmark_analyses`,
   `benchmark_submissions`, `generation_requests`, `brief_versions`,
   `planning_sessions`, `product_fact_sheets`, `intake_submissions`,
   `reference_template_preparations`, `project_views`, `project_events`, then
   `projects`.
4. Mark the cleanup completed only after all deletes succeed. Retry storage/DB errors;
   never restore access. Billing, credit ledger, and global audit rows are outside this
   delete transaction; `user_roles` are deleted earlier in the locked withdrawal transaction.

This order is a proposal for the next implementation task. The live export proves the
absence of project FKs, but cross-table UUID references are also `NO_FK`; the cleanup
service must therefore issue explicit, owner-scoped deletes and add regression tests
before any DDL or destructive operation.

## Backend comparison and current gaps

- Project entities with `project_id` are scalar UUID fields; no `@ManyToOne`/
  `@JoinColumn` relation or project cleanup cascade exists.
- All project repositories are generic `JpaRepository`; the only explicit deletes are
  `ProjectCommandReservationRepository.deleteByCommandKey` and
  `deleteByExpiresAtBefore` (`api-server/src/main/java/com/java/bukae/project/repository/ProjectCommandReservationRepository.java:16-18`).
- `ProjectStorageAssetService.deleteBucketAssets` deletes caller-selected paths under
  one owned prefix only; it is not account-cleanup/prefix deletion
  (`.../ProjectStorageAssetService.java:87-101`).
- No account withdrawal DDL, application implementation, production write, or deploy
  was performed in this audit.

## Plan changes required before Task 2

1. Add the live NO_FK table/key matrix above to the plan as an explicit schema gate.
2. Replace the cascade assumption with the cleanup service/repository delete contract
   and the ordered list above; verify every table against the target schema first.
3. Specify retention/anonymization owners for `ai_observability_events`, `audit_events`,
   `product_events`, `credit_history`, `refresh_tokens`, and `user_roles`.
4. Add tests for outbox fencing, storage-before-DB ordering, idempotent retries, billing
   retention, ledger retention, token revocation, and anonymized event projections.

## Verification and remaining risk

- Verified read-only: both operator CSV exports parsed locally; aggregate counts and
  scope keys reconciled; local JPA repositories/entities and `ops/database/*.sql`
  inspected; `git diff --check` is required after this report-only edit.
- No DB client/credentials were used by this lane; no SQL write was attempted.
- Remaining risk: external project tables may contain additional non-`project_id` links
  or workflow references not represented by the current entity inventory. Do not apply
  lifecycle DDL or implement destructive cleanup until the ordered delete contract and
  retention owners are approved.
