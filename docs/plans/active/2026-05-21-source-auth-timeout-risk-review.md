# 2026-05-21 Source Auth and Timeout Change Review

Date: 2026-05-21

Status: Active review - local verification passed, production rollout verification remains

Repos:

- `/Users/sehyeon/bukae/bukae-ai`
- `/Users/sehyeon/bukae/bukae-backend`

## Purpose

Review the latest local changes around benchmark source collection reliability before deployment.
The change set addresses Instagram/TikTok cookie visibility, TikTok cookie retry behavior, benchmark
download/probe timeout classification, and Grafana visibility for source-related failures.

## Reviewed Change Scope

AI worker changes:

- Added local Instagram/TikTok source auth health collection.
- Added worker startup and scheduled source-auth health logging.
- Added Prometheus gauges:
  - `bukae_benchmark_source_auth_health`
  - `bukae_benchmark_source_auth_cookie_file_present`
  - `bukae_benchmark_source_auth_required_cookie_present`
  - `bukae_benchmark_source_auth_cookie_file_age_hours`
- Split benchmark source timeout failure categories:
  - `benchmark_source_download_timeout`
  - `benchmark_source_probe_timeout`
- Changed TikTok download flow so no-cookie auth failures do not mask later cookie retry timeouts.
- Added tests for auth health, timeout classification, and TikTok retry precedence.

Backend monitoring changes:

- Added benchmark source failure panels to the AI quality dashboard.
- Added source auth health panels to the AI quality dashboard.
- Converted worker Loki panels in the failure investigation dashboard from JSON parsing to text-first
  LogQL/regexp queries because current `bukae-ai-worker` logs are text-first.
- Kept invalid URL type as a Loki search panel, not as a Prometheus source-failure metric, because
  API-level invalid URL rejection is not yet persisted as an AI failure event.

## Review Result

No release-blocking defect remains in the locally reviewed code path.

Issues found and corrected during review:

| Severity | Area | Issue | Resolution |
| --- | --- | --- | --- |
| High | Grafana / Loki | Worker panels used `| json` against text-first AI worker logs, which would hide matching worker failures. | Replaced worker panels with text-first `|~` and `regexp` LogQL queries. |
| Medium | Grafana / Prometheus | `benchmark_source_invalid_url_type` was included in Prometheus source failure table even though it is not yet emitted as an AI failure metric. | Removed it from Prometheus table; kept Loki text-search visibility. |
| Medium | Source auth health | Cookie-name detection could treat near-match names such as `sessionid_old` as valid `sessionid`. | Changed detection to exact Netscape cookie-name match plus exact header-style assignment. |
| Low | Source auth logs | Health logs exposed the local cookie file path. | Removed local cookie file path from log output and added regression assertion. |
| Medium | Metrics | Missing cookie age could leave a stale gauge value. | Unknown cookie age is now exported as `-1.0`. |
| Medium | Worker startup | Source-auth health logging could theoretically block worker startup if it raised unexpectedly. | Wrapped startup health check in a defensive guard. |
| Medium | Failure classification | No-cookie TikTok auth failure could mask a later cookie retry timeout. | Suppressed no-cookie auth failure when a cookie retry exists and separated download timeout category. |

## Verification

AI targeted tests:

```bash
cd /Users/sehyeon/bukae/bukae-ai
./venv/bin/python -m unittest tests.test_source_auth_health tests.test_metrics tests.test_temporal_worker tests.test_failure_classification tests.test_benchmark_source_materializer
```

Result: `Ran 60 tests in 0.032s`, `OK (skipped=2)`.

AI full regression:

```bash
cd /Users/sehyeon/bukae/bukae-ai
./venv/bin/python -m unittest discover -s tests
```

Result: `Ran 415 tests in 3.936s`, `OK (skipped=5)`.

Dashboard JSON validation:

```bash
cd /Users/sehyeon/bukae/bukae-backend
python3 -m json.tool ops/monitoring/grafana/dashboards/bukae-failure-investigation.json
python3 -m json.tool ops/monitoring/grafana/dashboards/bukae-ai-quality.json
```

Result: both dashboard JSON files parsed successfully.

## Remaining Risks

| Risk | Severity | Why it remains | Required follow-up |
| --- | --- | --- | --- |
| Grafana LogQL compatibility is not production-proven yet | Medium | JSON parsing is validated syntactically, but the dashboard queries still need to run against the deployed Loki/Grafana stack. | After deploy, open the failure investigation dashboard and run filters for known `project_id`, `workflow_id`, and `failure_category`. |
| Source auth metrics require a restarted AI worker | Medium | New gauges are emitted only after the deployed worker process starts and runs the startup/scheduled source-auth health check. | Deploy `bukae-ai`, confirm `/metrics` exposes the four `bukae_benchmark_source_auth_*` series, then verify Grafana table data. |
| Source auth panels show no data before first scrape | Low | The dashboard no longer uses `or vector(0)` because that creates an unlabeled synthetic row and hides the difference between missing metrics and real zero values. | Treat no data as expected until the AI worker emits and Prometheus scrapes the new gauges. |
| Cookie health check is local-file based only | Medium | It verifies file presence, readability, age, and required cookie names, but not whether Instagram/TikTok still accepts the session. | Treat health `ok` as preflight signal, not a guarantee. Keep actual download failure categories as source of truth. |
| Cookie export format coverage is intentionally narrow | Low | Exact detection supports Netscape cookie rows and `name=value` style strings. JSON/browser-specific exports may show as missing. | If a future cookie source uses JSON, add a parser and a fixture before changing detection behavior. |
| New timeout categories may be missing from some external consumers | Medium | Dashboards were updated locally, but any external alert or frontend text map that hard-codes `timeout` may not understand the split categories. | Search deployed backend/frontend configs before full rollout; verify failure UI for `benchmark_source_download_timeout` and `benchmark_source_probe_timeout`. |
| Invalid URL type is still not a persisted workflow failure | Medium | API-level rejection can happen before workflow failure persistence. Prometheus AI failure tables will not count it. | Implement explicit API validation event/persistence later, or keep relying on Loki panel for this category. |
| Deployment can reveal environment differences | Medium | Local tests mock downloader behavior and do not prove `gallery-dl`, `yt-dlp`, cookie permissions, or Prometheus scrape config on the GPU host. | Post-deploy smoke with YouTube, TikTok no-cookie fallback, and TikTok cookie retry path. |

## Deployment Gate

This change set is acceptable to deploy if the following are true:

1. `bukae-ai` deploy includes the new `source_auth_health.py` module.
2. AI worker starts cleanly and does not loop on source-auth health warnings.
3. API monitoring deployment includes updated Grafana dashboard JSON.
4. After deployment, Prometheus sees `bukae_benchmark_source_auth_health`.
5. A known worker failure can be found in Grafana by `project_id` and `failure_category`.
6. AI quality dashboard does not show unlabeled synthetic rows in the source-auth health table.

## Closure Criteria

Move this review to completed when:

- `bukae-ai` and monitoring dashboard changes are deployed.
- Source auth health metrics are visible in Grafana for both `INSTAGRAM` and `TIKTOK`.
- At least one real benchmark failure is correctly categorized as source auth, download timeout, probe timeout, or too long.
- No startup regression or metric scrape error is observed for 24 hours.
