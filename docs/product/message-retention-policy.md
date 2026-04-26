# Message Retention Policy

Status: deferred until post-MVP

## Purpose

Planning and generation are conversational AI workflows. The service needs enough message history to reproduce why a question was asked, why a planning step was considered sufficient, and how final outputs were generated.

For MVP, the product will keep the current functional message persistence and postpone a full compliance-grade retention policy. This document records the policy direction so the work is not lost.

## Why Messages Should Be Stored

- Conversation continuity: PT2 needs previous user answers and assistant questions to decide the next question or finalize.
- Debugging: operators need to inspect slot mapping, readiness decisions, and async workflow transitions.
- Quality review: generated planning, guide, and script outputs should be traceable to user-provided inputs.
- User support: disputes or bug reports need reproducible evidence of what was submitted and returned.
- Safety audit: AI decisions should have enough context for later review without relying only on transient logs.

## Message Classes

Store these as product data:

- User-visible user messages
  - `slot_answer`
  - `free_text` with `payload.answer_source=planning_pt2`
  - future generation review commands
- User-visible assistant messages
  - `clarifying_question`
  - final planning/generation status messages if they become transcript-visible
- Internal control messages
  - `planning_workspace_entered`
  - `finalize_planning`
  - `refresh_request`
  - `system_summary`
  - `planning_summary`
  - `candidate_angles`

UI may hide internal control messages, but the backend may retain them for workflow replay and audit.

## Data Minimization Rules

Do not store:

- JWTs, access tokens, refresh tokens, OAuth credentials, cookies, or authorization headers.
- Raw browser/session storage snapshots.
- Full third-party API responses unless needed as normalized analysis artifacts.
- Sensitive personal information that is not necessary for planning.

Prefer storing:

- `messageType`
- `role`
- `content`
- `createdAt`
- structured payload keys such as `event_type`, `answer_source`, `question_id`, `slot_key`
- workflow/session identifiers such as `projectId` and `planningSessionId`

When adding new payload fields, prefer canonical identifiers over raw free-form copies.

## MVP Position

For MVP:

- Keep storing `planning_messages` because the PT2 loop depends on them.
- Keep assistant PT2 questions as `clarifying_question` so the transcript is reproducible.
- Do not build a full retention/deletion automation yet.
- Do not use message history for model training or product analytics unless separately approved and disclosed.
- Keep privacy/user-facing policy language as a launch checklist item.

## Post-MVP Requirements

Before production launch, define and implement:

- Retention period
  - Example policy: retain project messages while the project exists, then delete or anonymize after 90-180 days.
- User deletion behavior
  - Project deletion should delete or anonymize related messages, generated artifacts, and analysis artifacts.
- Admin/debug access rules
  - Limit who can inspect raw transcripts.
  - Record admin access if operational tooling exposes transcripts.
- Export policy
  - Decide whether users can export project transcript and generated artifacts.
- PII handling
  - Add detection/redaction strategy for phone numbers, addresses, emails, and payment-like data if users can enter them.
- Terms and privacy copy
  - State that user inputs and AI messages are stored to generate outputs, maintain conversation context, debug errors, and provide support.
- Storage tiering
  - Decide whether old transcripts move to cheaper storage or are summarized/anonymized.

## Open Decisions

- Exact retention duration.
- Whether deleted projects are hard-deleted immediately or soft-deleted before purge.
- Whether assistant/internal control messages need the same retention period as user-visible messages.
- Whether benchmark analysis raw payload and planning transcript share one deletion policy.
- Whether generation prompts/responses should be stored as messages, project events, or separate audit records.

