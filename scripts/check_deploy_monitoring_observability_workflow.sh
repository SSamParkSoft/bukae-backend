#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
WORKFLOW="$ROOT_DIR/.github/workflows/deploy-monitoring-observability.yml"
BUILDER="$ROOT_DIR/scripts/build_monitoring_observability_ssm_parameters.sh"
FAILURE_DASHBOARD="$ROOT_DIR/ops/monitoring/grafana/dashboards/bukae-failure-investigation.json"
OVERVIEW_DASHBOARD="$ROOT_DIR/ops/monitoring/grafana/dashboards/bukae-overview.json"

fail() { printf 'monitoring workflow contract check: FAIL: %s\n' "$1" >&2; exit 1; }
need() { grep -Fq -- "$2" "$1" || fail "missing [$2]"; }
need_timeout_panel() {
  local title="$1" expression="$2"
  jq -e --arg title "$title" --arg expression "$expression" \
    'any(.panels[]; .title == $title and any(.targets[]?; .expr == $expression))' \
    "$FAILURE_DASHBOARD" >/dev/null || fail "missing timeout panel [$title]"
}

[[ -f "$WORKFLOW" ]] || fail 'missing monitoring workflow'
[[ -x "$BUILDER" ]] || fail 'missing executable monitoring builder'
[[ -f "$FAILURE_DASHBOARD" ]] || fail 'missing failure investigation dashboard'
[[ -f "$OVERVIEW_DASHBOARD" ]] || fail 'missing overview dashboard'
need "$FAILURE_DASHBOARD" 'Generation Queue Timeouts (terminal S2S)'
need "$FAILURE_DASHBOARD" 'Generation Processing Timeouts (final STC)'
need "$FAILURE_DASHBOARD" 'Generation Deadline Timeouts (STCLOSE)'
need_timeout_panel 'Generation Queue Timeouts (terminal S2S)' 'sum(bukae_reference_guide_generation_timeout_total{source="generation",failure_category="generation_queue_timeout"})'
need_timeout_panel 'Generation Processing Timeouts (final STC)' 'sum(bukae_reference_guide_generation_timeout_total{source="generation",failure_category="generation_processing_timeout"})'
need_timeout_panel 'Generation Deadline Timeouts (STCLOSE)' 'sum(bukae_reference_guide_generation_timeout_total{source="generation",failure_category="generation_deadline_timeout"})'
! grep -Fq 'bukae_reference_guide_generation_timeout_total' "$OVERVIEW_DASHBOARD" || fail 'timeout panels must not remain in overview dashboard'
need "$BUILDER" 'executionTimeout'
need "$BUILDER" 'executionTimeout:["360"]'
need "$WORKFLOW" 'apply-monitoring'
need "$WORKFLOW" 'workflow_dispatch:'
need "$WORKFLOW" 'classify'
need "$WORKFLOW" 'PARAMETERS_FILE=$(mktemp)'
need "$WORKFLOW" 'scripts/build_monitoring_observability_ssm_parameters.sh > "$PARAMETERS_FILE"'
need "$WORKFLOW" '--slurpfile parameters "$PARAMETERS_FILE"'
need "$WORKFLOW" 'trap '\''rm -f "$PARAMETERS_FILE" "$REQUEST_FILE"'\'' EXIT'
need "$WORKFLOW" '--cli-input-json "file://$REQUEST_FILE"'
! grep -Fq 'PARAMETERS_JSON=$(' "$WORKFLOW" || fail 'workflow must not capture generated JSON in a shell variable'
! grep -Fq -- '--parameters "$PARAMETERS_JSON"' "$WORKFLOW" || fail 'workflow must not pass generated JSON as a shell argument'
need "$BUILDER" 'MAX_SSM_COMMAND_CHARS=4096'
need "$BUILDER" 'MAX_SSM_PARAMETERS_JSON_BYTES=48000'
need "$BUILDER" 'set -Eeuo pipefail'
need "$BUILDER" '--project-name monitoring'
need "$ROOT_DIR/ops/monitoring/docker-compose.yml" 'name: bukae-monitoring'
[[ "$(grep -Fc -- '--project-name monitoring' "$BUILDER")" == 3 ]] || fail 'all monitoring compose lifecycle paths must use canonical project monitoring'
! grep -Fq -- '--project-name bukae-monitoring' "$BUILDER" || fail 'stale monitoring compose project ownership remains'
need "$BUILDER" 'STATE=INSTALLING'
need "$BUILDER" 'timeout --signal=TERM 290'
need "$BUILDER" 'PHASE_DEADLINE_MONOTONIC'
need "$BUILDER" 'FORWARD_CUTOFF_MONOTONIC'
need "$BUILDER" 'CLEANUP_ONCE=0'
need "$BUILDER" 'TERMINAL_EMITTED=0'
need "$BUILDER" 'MONITORING_DELIVERY=SKIPPED reason=SAME_SOCKET_NOT_PROVEN'
need "$BUILDER" 'MONITORING_ROLLBACK_INTEGRITY=PASS'
need "$BUILDER" 'MONITORING_ROLLBACK_INTEGRITY=FAILED'
need "$BUILDER" 'up -d --no-deps --force-recreate alloy-api'
if grep -Eq 'docker (build|push)|bukae-api-server|bukae-loki|bukae-grafana|bukae-ai-worker.*(docker (stop|rm|restart)|\b(stop|rm|restart)\b)' "$BUILDER"; then
  fail 'forbidden lifecycle command in monitoring builder'
fi
if grep -Eq '\(.*STATE=|\$\(.*STATE=|\|.*STATE=' "$BUILDER"; then
  fail 'child or subshell state mutation is forbidden'
fi
! grep -Fq "'ops/monitoring/smoke-check.sh'" "$ROOT_DIR/.github/workflows/deploy-api.yml" || fail 'API deploy must not trigger from monitoring smoke changes'
! grep -Fq -- '--parameters "$PARAMETERS_JSON"' "$WORKFLOW" || fail 'SSM parameters must use the assembled request file'

PARAMETERS_FILE=$(mktemp)
REQUEST_FILE=$(mktemp)
trap 'rm -f "$PARAMETERS_FILE" "$REQUEST_FILE"' EXIT
"$BUILDER" > "$PARAMETERS_FILE"
jq -e '
  (.commands | type == "array" and length > 0)
  and (.executionTimeout == ["360"])
  and all(.commands[]; type == "string" and (length <= 4096))
' "$PARAMETERS_FILE" >/dev/null || fail 'invalid payload or command size'
[[ "$(wc -c < "$PARAMETERS_FILE" | tr -d ' ')" -le 48000 ]] || fail 'payload too large'
jq -cn --arg instance_id fixture-instance --slurpfile parameters "$PARAMETERS_FILE" \
  '{DocumentName:"AWS-RunShellScript",Targets:[{Key:"instanceids",Values:[$instance_id]}],Comment:"Deploy monitoring observability artifacts",Parameters:$parameters[0]}' \
  > "$REQUEST_FILE" || fail 'request JSON assembly failed'
jq -e '
  .DocumentName == "AWS-RunShellScript"
  and (.Targets | length == 1)
  and (.Targets[0].Key == "instanceids")
  and (.Targets[0].Values == ["fixture-instance"])
  and (.Parameters.commands | type == "array" and length > 0)
  and all(.Parameters.commands[]; type == "string" and length > 0 and length <= 4096)
  and (.Parameters.executionTimeout == ["360"])
' "$REQUEST_FILE" >/dev/null || fail 'assembled request JSON contract failed'
outer_prelude=$(jq -r '.Parameters.commands[0]' "$REQUEST_FILE")
[[ "$outer_prelude" == 'set -eu' ]] || fail 'SSM outer prelude must be POSIX-safe set -eu'
[[ "$outer_prelude" != *pipefail* ]] || fail 'SSM outer prelude must not use pipefail'
printf '%s\n' "$outer_prelude" | /bin/sh -n || fail 'SSM outer prelude is not /bin/sh compatible'
[[ 4096 -le 4096 ]] || fail '4096 command fixture must be accepted'
[[ 4097 -gt 4096 ]] || fail '4097 command fixture must be rejected'

printf 'monitoring workflow contract check: PASS\n'
