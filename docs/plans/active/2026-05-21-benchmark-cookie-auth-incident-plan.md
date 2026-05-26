# 2026-05-21 Benchmark Cookie Auth Incident Plan

Date: 2026-05-21

Status: Active incident - Instagram cookie replacement and production verification required

Repos / Hosts:

- `/Users/sehyeon/bukae/bukae-ai`
- `/Users/sehyeon/bukae/bukae-backend`
- GPU worker host: `/home/bukae/bukae-ai`

## Purpose

Track and resolve the benchmark source download failures caused by invalid or incomplete platform
cookie files on the GPU worker host. This document is intentionally operational: the immediate
failure is not a model, Gemini, Temporal, or downloader timeout issue. The current incident is an
Instagram source authentication preflight failure.

## Current Finding

Three recent Instagram benchmark submissions failed before the source video download started.

Observed production worker failure:

```text
BenchmarkSourceAuthenticationError:
Instagram cookies file does not contain sessionid:
/home/bukae/bukae-ai/instagram_cookies.txt
```

Workflow classification:

```text
failure_category=benchmark_source_auth_required
retryable=false
summary="Instagram/TikTok 영상 접근 세션이 유효하지 않아 원본 영상을 가져오지 못했습니다."
```

Affected examples observed in the worker log:

| Time (KST) | Project ID | Submission ID | Platform | Failure |
| --- | --- | --- | --- | --- |
| 2026-05-21 10:45 | `6fbc986a-f0a6-408f-9172-77ec50bad5ce` | `5a78fb50-9654-4a0a-8209-eebfe8a0e81c` | Instagram | Cookie file lacks `sessionid` |
| 2026-05-21 10:46 | `83323749-f724-4715-a7b0-93e32b194821` | `3eb21097-7926-48b1-8f31-2e7fb632e2bf` | Instagram | Cookie file lacks `sessionid` |
| 2026-05-21 10:46 | `7d3130d3-aee4-4eaa-a8c9-dfd94d032a0f` | `b717cbc0-c713-4e35-9670-fd04274786ca` | Instagram | Cookie file lacks `sessionid` |

## Root Cause

The deployed Instagram cookie file exists, but it is not an authenticated Instagram session cookie
export.

Observed cookie names in `/home/bukae/bukae-ai/instagram_cookies.txt`:

```text
csrftoken
datr
dpr
ds_user_id
ig_did
ig_nrcb
mid
ps_l
ps_n
rur
```

Missing required cookie:

```text
sessionid
```

Therefore the current file is likely one of these:

- a logged-out Instagram cookie export,
- a partial browser cookie export,
- a cookie export from a browser state where Instagram login was no longer valid,
- or a file copied from the wrong browser/profile.

This failure is expected with the current validator. The validator should reject this file before
running `gallery-dl` or `yt-dlp`, because running downloaders with a known logged-out cookie only
creates slower, less clear failures.

## What This Is Not

This incident is not currently evidence of:

- Gemini analysis failure,
- Temporal worker registration failure,
- Supabase upload failure,
- `yt-dlp` or `gallery-dl` process timeout,
- API persistence failure,
- frontend polling failure.

The failure happens in the benchmark source materialization step before actual video analysis.

## Immediate Recovery Plan

1. Export a fresh Instagram cookie file from a browser that is actively logged into Instagram.
2. Verify the exported file contains `sessionid` by checking cookie names only, never cookie values.
3. Back up the current GPU host cookie file.
4. Replace `/home/bukae/bukae-ai/instagram_cookies.txt`.
5. Re-check cookie names on the GPU host.
6. Run one Instagram benchmark smoke test.
7. Confirm the worker log proceeds past `source_materialization` into upload / Gemini analysis.

Recommended non-secret validation command:

```bash
cut -f6 instagram_cookies.txt 2>/dev/null | sort | uniq -c
```

Pass condition:

```text
sessionid
```

must appear in the cookie-name list.

## Operational Guardrails

Cookie files are secrets. Do not:

- paste cookie values into chat, Notion, Slack, logs, or GitHub,
- commit cookie files,
- log local cookie file paths from application code,
- expose raw cookie names beyond required health metadata if avoidable,
- upload cookie files to shared document systems.

Allowed operational checks:

- file exists,
- file age,
- required cookie name exists,
- platform health status,
- failure category and affected project/submission IDs.

## Required Monitoring Behavior

The deployed AI worker should expose or log source-auth health without leaking values.

Expected signals after the source-auth health work is deployed:

- `bukae_benchmark_source_auth_health`
- `bukae_benchmark_source_auth_cookie_file_present`
- `bukae_benchmark_source_auth_required_cookie_present`
- `bukae_benchmark_source_auth_cookie_file_age_hours`

Expected operational interpretation:

| Signal | Healthy meaning | Incident meaning |
| --- | --- | --- |
| required cookie present | `sessionid` exists for Instagram/TikTok where required | cookie export is incomplete or logged out |
| file age | cookie freshness can be reviewed | stale cookie may expire or be revoked |
| auth health | preflight cookie shape is usable | actual platform auth still needs a real smoke test |

Important limitation: a cookie file can contain `sessionid` and still fail if Instagram invalidates
the session. Cookie health is a preflight signal, not a guarantee.

## Reproduction / Investigation Commands

GPU worker process and deployed revision:

```bash
ssh bukae-gpu "ps -ef | grep -E 'temporal|bukae|worker' | grep -v grep"
ssh bukae-gpu "cd /home/bukae/bukae-ai && git log -1 --oneline && git status --short"
```

Recent benchmark source failures:

```bash
ssh bukae-gpu "cd /home/bukae/bukae-ai && grep -Ein 'BenchmarkSource|benchmark_source_auth_required|source_materialization|Completing activity as failed|Traceback' logs/bukae-ai-temporal.log | tail -n 200"
```

Cookie presence without leaking values:

```bash
ssh bukae-gpu "cd /home/bukae/bukae-ai && ls -l instagram_cookies.txt tiktok_cookies.txt 2>/dev/null || true"
ssh bukae-gpu "cd /home/bukae/bukae-ai && cut -f6 instagram_cookies.txt 2>/dev/null | sort | uniq -c"
ssh bukae-gpu "cd /home/bukae/bukae-ai && cut -f6 tiktok_cookies.txt 2>/dev/null | sort | uniq -c"
```

## Fix Scope

Immediate fix:

- Replace the Instagram cookie file with a valid logged-in cookie export.

Code / monitoring fix already planned separately:

- Keep source-auth health checks in the AI worker.
- Keep source-auth panels in Grafana.
- Keep source-auth failure category searchable by project ID, submission ID, workflow ID, and email
  where the backend log context contains it.

Out of scope for this incident:

- automatic Instagram login,
- storing platform account credentials,
- bypassing platform auth requirements,
- changing the benchmark analysis model,
- frontend changes.

## Remaining Risks

| Risk | Severity | Why it matters | Mitigation |
| --- | --- | --- | --- |
| Instagram session expires again | High | Cookie-based platform access is inherently brittle. | Add visible cookie age/health monitoring and refresh before expiry. |
| Cookie file has `sessionid` but session is revoked | High | Name-based health can pass while real download fails. | Keep real smoke test as final verification. |
| Wrong browser profile export | Medium | Exported file may look valid but belong to the wrong account/session. | Verify with a private/restricted Instagram URL smoke test. |
| Cookie values leak during debugging | High | Cookie values are account secrets. | Only inspect cookie names and operational metadata. |
| Worker keeps running with stale cookie after replacement assumptions | Low | Current code reads file at request time, but scheduled health metrics may lag. | Restart worker only if immediate metric refresh is required. |
| TikTok and Instagram auth failures get conflated | Medium | Different platforms have different downloader behavior and cookies. | Keep platform-specific health rows and failure labels. |

## Verification Checklist

- [ ] New Instagram cookie file contains `sessionid`.
- [ ] Old cookie file is backed up on the GPU host.
- [ ] New cookie file is copied to `/home/bukae/bukae-ai/instagram_cookies.txt`.
- [ ] Cookie values were not printed or committed.
- [ ] Instagram benchmark smoke reaches past `source_materialization`.
- [ ] Worker log no longer emits `Instagram cookies file does not contain sessionid`.
- [ ] If deployed, Grafana source-auth health shows Instagram required cookie present.
- [ ] A failed source-auth case is searchable in Loki/Grafana by project/submission/workflow identifiers.

## Closure Criteria

Move this document out of `active` when:

- Instagram benchmark smoke succeeds with the replaced cookie file.
- No `benchmark_source_auth_required` failures from missing Instagram `sessionid` occur for 24 hours.
- Source-auth health metrics or logs show the expected Instagram cookie preflight state.
- The operational cookie refresh process is documented for the team without exposing cookie values.
