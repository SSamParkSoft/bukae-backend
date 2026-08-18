# Minimal Backend/AI Deployment Design

**Date:** 2026-08-19
**Status:** Approved design; documentation-only decision record
**Owner:** Backend Lead
**Scope:** Whole-candidate Backend and AI integration and deployment

This document records the minimal deployment design. Creating this document does
not change product code, resources, tests, workflows, branches, remotes, images,
or production state.

## 1. Fixed candidates and integration rule

The complete candidate histories are intentionally in scope:

- Backend: `2c2af835782e81dd96230652d593da5adc069c2e`
- AI: `8d05be343896db054072a93a29b41af59b0237ca`

Each candidate is integrated as a whole into a newly created promotion branch
based on a freshly read live `origin/main` in its own repository. The current
local `origin/main` is not authoritative; the live SHA must come from a fresh
`git ls-remote --symref origin HEAD` and `git ls-remote origin
refs/heads/main` immediately before promotion.

Promotion uses a non-filtering `git merge --no-ff` of the exact candidate SHA.
Cherry-pick, squash, rebase-as-substitution, selective file copying, and
omitting candidate commits are not allowed. A merge conflict is a hard stop;
the conflicted tree is not resolved by this design.

The promotion branch names for this design are:

- Backend: `codex/stage-a-backend-20260818170146-bacd69`
- AI: `codex/stage-a-ai-20260818170146-bacd69`

No production `main` branch is force-updated. If repository protection requires
a pull request, the promotion branch is pushed through the existing non-force
path and the exact PR and resulting commit are recorded before any artifact
publication or deployment authorization.

## 2. Preservation and change boundary

Every existing Backend and AI commit, resource, test, workflow, and V1 file is
preserved. Nothing is deleted, renamed, disabled, filtered, or replaced as part
of this design. Frontend work and cleanup work are outside this design.

During later verification, an existing CI/build/deploy blocker may be fixed only
when all of the following are true: the blocker is reproduced by an existing
gate, the smallest fix is confined to the affected existing CI/build/deploy
surface, the fix introduces no new abstraction or compatibility layer, and the
same gate is rerun successfully. No V1 drain mechanism, transition gate, or
additional deployment framework may be added.

## 3. Existing verification gates

Backend uses its existing repository gates:

```text
python3 scripts/check_agent_docs.py
bash scripts/check_deploy_api_workflow.sh
cd api-server && ./gradlew --no-daemon test postgresTest bootJar
```

AI uses its existing repository gates:

```text
python -m pip install --upgrade pip
python -m pip install -r requirements.txt
sudo apt-get update && sudo apt-get install --yes --no-install-recommends ffmpeg
python scripts/check_agent_docs.py
python scripts/check_runtime_contracts.py
python -m unittest discover -s tests
python -m unittest tests.test_ai_deployment_contract
python -m unittest tests.test_production_artifacts
```

The AI deployment workflow's existing forbidden-legacy scans must return no
match for both legacy Whisper/CUDA symbols and legacy Gemini transcript-runner
symbols. The existing image build remains Buildx `linux/amd64` with
`push=false` for the build gate. A publish result must provide the exact image
digest used by the existing digest-pinned deployment path.

## 4. Existing artifact and deployment path

After both complete candidates pass their repository gates and image builds,
artifact publication and deployment use only the existing paths:

1. Existing GitHub Actions builds and publishes the Backend and AI images to
   Docker Hub using the repository's existing credentials and `github.sha`
   provenance.
2. The published image repository and immutable digest are recorded exactly;
   deployment uses the existing digest-pinned image reference.
3. Existing AWS OIDC authentication and SSM command execution deploy the AI
   worker first, then the Backend API.
4. No direct Docker, EC2, AWS, SSM, registry, or production configuration
   command is introduced by this design.

Deployment is not considered successful merely because an image was published.
The existing action must complete its own command, container, and health gates
for each service before the next service is accepted.

## 5. Health and rollback criteria

The existing health checks are authoritative; no new readiness API or health
abstraction is added.

AI success requires all existing signals:

- the worker container is running without restart, OOM, or non-zero exit;
- the existing metrics probe at `http://127.0.0.1:9808/metrics` reports
  `bukae_worker_up 1` and `bukae_temporal_client_up 1`;
- existing startup logs show Temporal client connection, ProjectWorkflow
  registration, and ReferenceIntelligenceAiWorker registration;
- the existing Temporal readiness check passes against `temporal:7233` and
  emits `TEMPORAL_ONLY_READINESS=PASS` and `TEMPORAL_READINESS=PASS`, with
  `AI_READINESS=PASS` when the worker is present.

Backend success requires the existing container health and liveness/readiness
checks to pass, including the existing API health endpoint and reference
analysis readiness surface. Any failed health check, digest mismatch, startup
failure, OOM, unexpected restart, or ambiguous result is a deployment failure.

On health failure, the existing deployment action rolls the affected service
back to its previously running image and captured environment. Existing
rollback evidence must show the applicable success/failure marker and the
previous/restored Docker image `Id` and `RepoDigests`. The existing markers are
`APPLIED`, `ROLLBACK_ATTEMPTED`, `RESTORED_PREVIOUS_IMAGE`, and
`FIRST_DEPLOY_NO_PREVIOUS_IMAGE`. No new rollback mechanism is introduced.

## 6. Success criteria

The deployment design is successful only when every condition below is recorded:

1. Both live-main SHAs were freshly observed and both full candidate histories
   were merged without conflict into their named promotion branches.
2. No candidate commit, existing resource, test, workflow, or V1 file was
   deleted, filtered, or omitted.
3. Existing Backend and AI test, forbidden-legacy, and image-build gates pass.
4. Published Backend and AI images have exact immutable digests, and deployment
   references those digests rather than a mutable tag.
5. AI deploys and passes all existing worker, Temporal, metrics, and container
   health checks before Backend deployment is accepted.
6. Backend then deploys and passes all existing API health and reference-analysis
   readiness checks.
7. If any health gate fails, existing rollback restores the prior image and
   environment and records the required Docker identity evidence.
8. Frontend and cleanup remain untouched and out of scope.

## 7. Explicit non-goals and no-deletion constraint

This design does not authorize or require:

- deletion or cleanup of V1 code, resources, tests, workflows, or fixtures;
- a V1 drain or in-flight transition mechanism;
- a transition gate, compatibility layer, new abstraction, or new health API;
- Frontend deployment or Frontend code changes;
- direct production configuration mutation outside the existing GitHub
  Actions/Docker Hub/AWS OIDC/SSM paths;
- database/schema changes, data migration, traffic experiments, or cleanup;
- force push, production `main` mutation, or deployment without exact artifact
  evidence.

## 8. Self-review

- Candidate SHAs, promotion branch names, existing gate commands, deployment
  order, health markers, and rollback markers are explicit.
- The document contains no unresolved marker or placeholder.
- The design preserves all existing files and commits and permits only a
  reproduced, minimal fix to an existing CI/build/deploy blocker during later
  verification.
- No product implementation is included in this documentation-only change.
