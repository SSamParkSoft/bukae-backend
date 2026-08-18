# Implementation Plan: Minimal Backend/AI Deployment

> For agentic workers: execute this plan only after the separate authorization
> for the applicable stage. This plan is a deployment procedure, not permission
> to mutate a repository, registry, AWS account, or production.

**Goal:** Integrate the complete approved Backend and AI candidates into fresh
live-main promotion branches, verify existing gates and immutable artifacts, and
document the existing AI-before-Backend hard-cutover release procedure. This
docs/plan-only task performs no deployment; a later release authorization uses
the accepted V1-loss consequence through the existing paths.

**Architecture:** Each repository keeps its existing runtime and deployment
surface. A whole-history promotion branch is created from a freshly observed
live `origin/main`; the exact candidate is merged with `git merge --no-ff`.
Existing CI builds and existing service health/rollback helpers remain the only
execution mechanisms.

**Tech Stack:** Git, GitHub Actions, Docker Buildx, Docker Hub, AWS OIDC,
AWS SSM, Bash, `jq`, Java/Gradle, Python/unittest, Temporal readiness helpers,
and the existing Backend/AI deployment scripts.

## Global constraints

- Preserve every existing Backend and AI commit, resource, test, workflow,
  fixture, and V1 file. Delete, rename, disable, filter, or replace nothing.
- Integrate the full Backend candidate
  `2c2af835782e81dd96230652d593da5adc069c2e` and full AI candidate
  `8d05be343896db054072a93a29b41af59b0237ca`; do not cherry-pick, squash,
  selectively copy, or omit commits.
- A merge conflict is a hard stop. Do not resolve it under this plan and do not
  substitute a filtered history.
- Do not edit a CI/build/deploy blocker during this reviewed execution. If a
  reproduced blocker requires an edit, create a new candidate and digest and
  obtain a new plan, Peer agreement, and Main review. No V1 drain, transition
  gate, compatibility layer, new health API, deployment framework, or new
  abstraction is allowed.
- Frontend and cleanup are excluded.
- This plan-only task changes no product code, resources, tests, workflows,
  branches, remotes, images, or production state.
- The current task ends after documentation review and performs no promotion,
  publish, deploy, traffic enablement, or rollback. For a later authorized
  hard cutover, the old AI worker is stopped/replaced and queued/running V1
  analyses may fail or be abandoned; no stored files/resources are deleted.
  This is an accepted runtime consequence, not a new transition gate or
  infrastructure change.
- Do not print credentials, cookies, provider payloads, database values, raw
  SSM secrets, or unredacted production logs in evidence.

## Base, approval, and evidence sources

- Approved design:
  `/Users/phw/bukae-backend/docs/superpowers/specs/2026-08-19-minimal-backend-ai-deployment-design.md`
  at `44b8c6eba3e6ead114b1d32a3db77205111ccb3a`.
- Backend advisor-context:
  `/Users/phw/bukae-backend/.bukae-memory/cache/20260818170737-ca892d/advisor-context.md`.
- AI advisor-context:
  `/Users/phw/bukae-ai/.bukae-memory/cache/20260818170737-ca892d/advisor-context.md`.
  Its SHA-256 is
  `8f0a73e2a94431eb41140b8cd55cc9e34f9a4e659f6c4d047ba3db30d34844e2`.
  The AI Lead owns this file and must keep the fixed headings `현재 구조`,
  `관련 symbol`, `필요 범위`, `제외 범위`, `계약`, `검증`, and `위험`.
- Shared contract and fixture digests remain unchanged from the approved design;
  no API/schema/event/lifecycle contract is renegotiated by this plan.
- Backend fresh live main observed during planning:
  `8bb26ab40d9e7d30445025cb12fd3a197a13097c` from both
  `git ls-remote --symref origin HEAD` and
  `git ls-remote origin refs/heads/main`.
- AI fresh live main observed by the AI Lead:
  `52359643abbeadf757a9589d46a8d24b8790b3c1`. The candidate is not an
  ancestor of that live main (`candidate..live-main=46`,
  `live-main..candidate=9`); this is expected to be resolved only by the
  authorized whole-candidate merge, never by filtering.

## Irreversible authorization boundaries

Each boundary is explicit and independent. A later boundary is not implied by
approval of an earlier one.

1. Approve this plan and peer/Main contract review.
2. Create promotion worktrees and merge the full candidates.
3. Push promotion branches or open/merge a required PR into remote `main`.
4. Publish Docker Hub images and record immutable digests.
5. Obtain separate production deployment authorization for the accepted hard
   cutover consequence.
6. Dispatch the existing AI deployment workflow, which stops/replaces the old
   worker.
7. Dispatch the existing Backend deployment workflow.
8. Execute an existing service rollback after a failed health gate.

This current docs/plan-only task crosses none of the operational boundaries.
The later production deployment and rollback boundaries remain separate and
require explicit authorization.

## Task 1 — Refresh provenance and create isolated promotion worktrees

Repositories: `/Users/phw/bukae-backend` and the AI Lead's
`/Users/phw/bukae-ai`.

Use fresh remote output, not local tracking refs:

```bash
git -C /Users/phw/bukae-backend ls-remote --symref origin HEAD
git -C /Users/phw/bukae-backend ls-remote origin refs/heads/main
git -C /Users/phw/bukae-backend cat-file -e 2c2af835782e81dd96230652d593da5adc069c2e^{commit}
git -C /Users/phw/bukae-ai ls-remote --symref origin HEAD
git -C /Users/phw/bukae-ai ls-remote origin refs/heads/main
git -C /Users/phw/bukae-ai cat-file -e 8d05be343896db054072a93a29b41af59b0237ca^{commit}
```

The live `HEAD` symref and `refs/heads/main` SHA must agree in each repository.
If either candidate object is unavailable, stop before creating a promotion
branch. Preserve the AI Lead's existing `.codex-worktrees/` and all untracked
user-owned files.

Use these exact promotion branch names from the approved design:

- Backend: `codex/stage-a-backend-20260818170146-bacd69`
- AI: `codex/stage-a-ai-20260818170146-bacd69`

Use isolated temporary worktrees so the current Backend branch and the AI
worktree containing preserved `.codex-worktrees/` are not switched or cleaned:

```bash
git -C /Users/phw/bukae-backend fetch --no-tags origin \
  refs/heads/main:refs/remotes/origin/stage-a-live-main-20260818170737-ca892d
git -C /Users/phw/bukae-backend worktree add -b \
  codex/stage-a-backend-20260818170146-bacd69 \
  /private/tmp/bukae-backend-promotion-20260818170737-ca892d \
  refs/remotes/origin/stage-a-live-main-20260818170737-ca892d

git -C /Users/phw/bukae-ai fetch --no-tags origin \
  refs/heads/main:refs/remotes/origin/stage-a-live-main-20260818170737-ca892d
git -C /Users/phw/bukae-ai worktree add -b \
  codex/stage-a-ai-20260818170146-bacd69 \
  /private/tmp/bukae-ai-promotion-20260818170737-ca892d \
  refs/remotes/origin/stage-a-live-main-20260818170737-ca892d
```

Before each `worktree add`, an existing branch with the same name is a stop
condition; do not delete, reset, or overwrite it.

## Task 2 — Merge the complete candidates without filtering

Run in the corresponding isolated worktree:

```bash
git -C /private/tmp/bukae-backend-promotion-20260818170737-ca892d \
  merge --no-ff 2c2af835782e81dd96230652d593da5adc069c2e \
  -m "merge full Backend deployment candidate"
git -C /private/tmp/bukae-ai-promotion-20260818170737-ca892d \
  merge --no-ff 8d05be343896db054072a93a29b41af59b0237ca \
  -m "merge full AI deployment candidate"
```

After each merge, prove the exact candidate is present:

```bash
git -C /private/tmp/bukae-backend-promotion-20260818170737-ca892d \
  merge-base --is-ancestor 2c2af835782e81dd96230652d593da5adc069c2e HEAD
git -C /private/tmp/bukae-ai-promotion-20260818170737-ca892d \
  merge-base --is-ancestor 8d05be343896db054072a93a29b41af59b0237ca HEAD
```

If either merge returns nonzero, shows conflict markers, or leaves an index
with unmerged paths, stop immediately and report `git status --short` and the
conflicting paths. Do not run tests on a conflicted tree, resolve files, abort
over user-owned changes, or continue to the other repository's publish stage.

## Task 3 — Run existing repository gates and stop on blockers

### Backend gates

Run from the promoted Backend worktree:

```bash
python3 scripts/check_agent_docs.py
bash scripts/check_deploy_api_workflow.sh
cd api-server && ./gradlew --no-daemon test postgresTest bootJar
```

The focused deployment contract must report `deploy workflow contract check:
PASS`; the Gradle gate must report successful `test`, `postgresTest`, and
`bootJar` tasks. A Docker/Testcontainers daemon blocker is recorded as a
blocker, not bypassed by changing tests.

### AI gates

The AI Lead runs from the promoted AI worktree:

```bash
python -m pip install --upgrade pip
python -m pip install -r requirements.txt
sudo apt-get update && sudo apt-get install --yes --no-install-recommends ffmpeg
python scripts/check_agent_docs.py
python scripts/check_runtime_contracts.py
python -m unittest discover -s tests
python -m unittest tests.test_ai_deployment_contract
python -m unittest tests.test_production_artifacts
```

The existing forbidden-legacy scans must return no matches:

```bash
rg -n -i --glob '!*.md' --glob '!docs/**' \
  'faster[-_]?whisper|WhisperModel|(^|[^[:alnum:]])cuda([^[:alnum:]]*)' \
  src requirements.txt Dockerfile .dockerignore tests
rg -n \
  'GeminiBenchmarkTranscriptExtractionRunner|gemini_(subtitle|narration|transcript)|transcript_extraction_runner' \
  src requirements.txt tests
```

The existing AI image build remains `docker/build-push-action@v6`,
`platforms=linux/amd64`, and `push=false` for the build gate. The Backend
workflow's existing build/publish surface is `.github/workflows/deploy-api.yml`
with `docker/build-push-action@v5`, tags `${{ github.sha }}` and `latest`, and
`push: true` only in the existing publish job.

If a gate fails, record the exact command and stop. Do not edit the affected
workflow, builder, contract checker, or product surface in this reviewed
candidate. A required edit creates a new candidate/digest and requires a new
plan, Peer agreement, and Main review.

## Task 4 — Promotion branch evidence and artifact preparation

Record for each repository: fresh live-main SHA, promotion branch SHA,
candidate ancestor result, merge commit, test commands/results, workflow run
URL/ID, and clean/dirty state. Verify no candidate files were omitted with:

```bash
git -C /private/tmp/bukae-backend-promotion-20260818170737-ca892d \
  diff --name-status refs/remotes/origin/stage-a-live-main-20260818170737-ca892d...HEAD
git -C /private/tmp/bukae-ai-promotion-20260818170737-ca892d \
  diff --name-status refs/remotes/origin/stage-a-live-main-20260818170737-ca892d...HEAD
```

Before publishing, both image builds must pass with no production push. After
the separate publish authorization, record:

- exact repository name and source `github.sha` for each image;
- Docker Hub `RepoDigest` and immutable
  `repository@sha256:` followed by the exact 64-hex digest;
- `docker buildx imagetools inspect` output or the existing action's digest
  output proving the digest belongs to the exact promoted commit;
- the final GitHub Actions run ID and successful publish step.

No mutable `latest` reference is accepted as deployment evidence. If an
existing workflow cannot produce or independently verify an immutable digest,
publishing stops and the missing evidence is a concrete deploy blocker.

## Task 5 — Existing GitHub Actions refs and release sequencing

The current Backend workflow contract is exact and unchanged by this plan:

- `workflow_dispatch` exists with no declared inputs;
- `push` runs only for `main` and the existing API/builder/workflow paths;
- `API_IMAGE_TAG` is `${{ github.sha }}`;
- the workflow runs API tests, PostgreSQL smoke tests, `bootJar`, the deploy
  contract checker, Docker Hub login, Buildx publish, AWS credentials, and SSM
  send/polling.

The AI workflow contract and its inputs are authoritative from the AI Peer
context. `AI_IMAGE_REPOSITORY` is `vars.AI_IMAGE_REPOSITORY` or the existing
`secrets.DOCKER_USERNAME/bukae-ai-worker` fallback; `IMAGE_TAG` is `github.sha`;
publish emits `steps.build.outputs.digest`; and deployment requires
`vars.AI_CD_ENABLED` to be exactly `true`. It requires the existing
main/workflow-dispatch path, Docker Hub publish evidence, AWS OIDC/SSM, and the
exact `AI_IMAGE_REPOSITORY@AI_IMAGE_DIGEST` ref. The existing AI deployment
polls `aws ssm get-command-invocation` up to 72 times at 5-second intervals and
requires terminal `Success`. No new workflow input or deployment path is
invented.

After separate authorization to merge promotion branches, merge through the
existing protected-branch mechanism and record the exact resulting remote
`main` SHA for each repository. If a PR is required, use the non-force PR path;
do not push a promotion branch over an existing ref and do not force-update
`main`.

## Task 6 — AI-first hard-cutover deployment procedure (reserved)

After exact promoted remote AI `main` SHA, AI image repository, and immutable
digest are recorded, obtain the separate production deployment authorization.
Confirm
the existing repository variable and dispatch the workflow at that exact ref:

```bash
# Reserved for a separately authorized production release; do not run in this
# docs/plan-only task.
gh variable get AI_CD_ENABLED --repo SSamParkSoft/bukae-ai
gh workflow run deploy-ai-worker.yml --repo SSamParkSoft/bukae-ai --ref "$AI_MAIN_SHA"
gh run list --repo SSamParkSoft/bukae-ai --workflow deploy-ai-worker.yml \
  --commit "$AI_MAIN_SHA" --limit 1 \
  --json databaseId,status,conclusion,url
gh run watch "$AI_RUN_ID" --repo SSamParkSoft/bukae-ai --exit-status
```

The variable output must be exactly `true`; otherwise stop. The AI Lead records
the exact workflow run, Docker Hub digest, `steps.build.outputs.digest`, and
SSM command ID from the authoritative AI advisor-context.

Monitor only existing signals. AI passes when the container is running with
`running=0`/false failure state, `RestartCount=0`, and `OOMKilled=false`, the
in-container probe at
`http://127.0.0.1:9808/metrics` reports `bukae_worker_up 1` and
`bukae_temporal_client_up 1`, startup logs contain Temporal client connection,
ProjectWorkflow registration, and ReferenceIntelligenceAiWorker registration,
and the existing readiness helpers report
`TEMPORAL_ONLY_READINESS=PASS`, `TEMPORAL_AI_RECONCILE=PASS`,
`TEMPORAL_READINESS=PASS`, and `AI_READINESS=PASS` when the worker is present.
The helpers are `/usr/local/sbin/bukae-temporal-only-readiness` and
`/usr/local/sbin/bukae-reconcile-temporal-ai`. They verify private
`temporal:7233`, the default namespace, and 168-hour retention. The Temporal endpoint is
`temporal:7233` with host binding `127.0.0.1:7233->7233/tcp`.

The existing action stops/replaces the old AI worker. The accepted consequence
is that queued/running V1 analyses may fail or be abandoned; there is no
requirement to preserve or finish them, and no stored files/resources are
deleted. Any digest mismatch, failed marker, restart, OOM, failed SSM
invocation, or ambiguous health result stops before Backend deployment.

## Task 7 — Backend-second deployment procedure (reserved)

After the authorized AI hard cutover passes and the separate Backend deployment
authorization is granted,
dispatch the existing Backend workflow at the exact promoted Backend `main`
SHA:

```bash
# Reserved for a separately authorized production release; do not run in this
# docs/plan-only task.
gh workflow run deploy-api.yml --repo SSamParkSoft/bukae-backend --ref "$BACKEND_MAIN_SHA"
gh run list --repo SSamParkSoft/bukae-backend --workflow deploy-api.yml \
  --commit "$BACKEND_MAIN_SHA" --limit 1 \
  --json databaseId,status,conclusion,url
gh run watch "$BACKEND_RUN_ID" --repo SSamParkSoft/bukae-backend --exit-status
```

Because the current `workflow_dispatch` declares no inputs, use the existing
dispatch ref and do not invent flags. The existing workflow submits
`AWS-RunShellScript` through:

```bash
aws ssm send-command --document-name AWS-RunShellScript
aws ssm get-command-invocation --command-id "$COMMAND_ID" --instance-id "$INSTANCE_ID"
```

The existing workflow validates a nonempty command ID and polls for up to 300
seconds with bounded lookups. Record the SSM command ID, terminal status,
redacted output markers, deployed image digest, and container identity.

The existing Backend builder must report Docker health success, `API_LIVENESS=PASS`
from `http://127.0.0.1:8080/actuator/health/liveness`, and
`REFERENCE_ANALYSIS_READINESS=PASS` from
`http://127.0.0.1:8080/actuator/health/reference-analysis`. Existing temporal
preflight must report `TEMPORAL_PRECHECK=PASS`; source synchronization must
report `SMOKE_CHECK_SOURCE_SYNC=PASS` and its staged/installed SHA markers.

## Task 8 — Existing rollback and final handoff (reserved)

If the separately authorized deployment reaches runtime, an AI health failure
uses the existing AI deployment helper rollback path;
do not manually replace a container or invent a fallback. The helper's
authoritative markers are `APPLIED`, `ROLLBACK_ATTEMPTED`,
`RESTORED_PREVIOUS_IMAGE`, and `FIRST_DEPLOY_NO_PREVIOUS_IMAGE`, with rollback
  records under its existing `/var/lib/bukae-ai-worker/rollback/` paths. The
  helper uses `docker stop --time 60`, `docker rm`, and the captured old image
  ID, environment, and networks. It verifies the new image's exact amd64
  `RepoDigest` before replacement. Because the helper does not persist the old
  repository `RepoDigest`, capture pre-rollback and post-rollback
  `docker inspect` evidence separately; changing the helper requires a new
  approval.

On any Backend start or health failure, the existing SSM builder removes the
failed `bukae-api-server` and runs the captured `OLD_IMAGE` using
`/tmp/bukae-api-old.env` when available. Preserve the existing Docker identity
evidence and record both prior and restored `Id` and `RepoDigests`. Do not run
`docker image prune`, force-remove images, or delete unrelated containers.

If rollback evidence is missing, the prior image cannot be identified, or the
restored service does not pass its existing health checks, the release remains
blocked and requires separate operator direction.

Current docs/plan-only handoff must include the plan/spec commits, peer/Main
review digests, worktree status, all changed files, and confirmation that no
deployment or production mutation occurred. A future release handoff includes
the accepted V1-loss consequence, exact promoted SHAs, image digests, workflow
and SSM evidence, health markers, and rollback markers.

## Expected files and ownership

This task commits only the amended design and plan documents. No future
execution may edit the reviewed candidate in place; a required CI/build/deploy
fix needs a new candidate, digest, plan, Peer agreement, and Main review. It
may not touch product behavior, V1 resources, Frontend, cleanup, or another
unapproved repository. AI-owned implementation and evidence remain under the
AI Lead's repository and advisor-context.

## Self-review checklist

- [x] Both exact candidate SHAs and exact promotion branch names are present.
- [x] Fresh live-main commands, full merge commands, ancestor checks, and
      conflict stop behavior are executable and unambiguous.
- [x] Existing Backend/AI test, forbidden-legacy, image-build, workflow,
      health, SSM, digest, monitoring, and rollback evidence is named.
- [x] AI-before-Backend order and every irreversible authorization boundary are
      explicit.
- [x] The current task is docs/plan-only, while the later AI-first hard cutover
      and Backend deployment remain separately authorized procedures.
- [x] The accepted consequence is explicit: old AI worker stop/replace, V1
      queued/running loss allowed, and stored files/resources not deleted.
- [x] No deletion, V1 drain, transition gate, compatibility layer, new
      abstraction, Frontend work, or cleanup is proposed.
- [x] No unresolved placeholder, unknown future SHA, or mutable-only artifact
      reference remains in the plan.
