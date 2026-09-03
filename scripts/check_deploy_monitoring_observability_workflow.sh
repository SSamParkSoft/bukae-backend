#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
WORKFLOW="$ROOT_DIR/.github/workflows/deploy-monitoring-observability.yml"
HELPER="$ROOT_DIR/scripts/deploy-monitoring-on-runner.sh"
SUDOERS="$ROOT_DIR/ops/monitoring/sudoers/bukae-deploy-monitoring-runner"

fail() { printf 'monitoring workflow contract check: FAIL: %s\n' "$1" >&2; exit 1; }
need() { grep -Fq -- "$2" "$1" || fail "missing [$2]"; }
forbidden() { ! grep -Fq -- "$2" "$1" || fail "unexpected [$2]"; }

[[ -f "$WORKFLOW" ]] || fail 'missing workflow'
[[ -x "$HELPER" ]] || fail 'missing monitoring helper'
[[ -f "$SUDOERS" ]] || fail 'missing monitoring sudoers policy'

need "$WORKFLOW" 'runs-on: [self-hosted, Linux, X64, bukae-production-deploy]'
need "$WORKFLOW" "vars.MONITORING_CD_ENABLED == 'true'"
need "$WORKFLOW" 'readonly staged_dir=/var/tmp/bukae-monitoring-staged'
need "$WORKFLOW" 'cp -a "$GITHUB_WORKSPACE/ops/monitoring/." "$staged_dir/"'
need "$WORKFLOW" 'sudo -n test -f /etc/bukae-monitoring/compose.env'
need "$WORKFLOW" "sudo -n stat -c '%u:%g:%a' /etc/bukae-monitoring/compose.env"
need "$WORKFLOW" 'readonly helper_target=/usr/local/sbin/bukae-deploy-monitoring'
need "$WORKFLOW" 'readonly sudoers_target=/etc/sudoers.d/bukae-deploy-monitoring-runner'
need "$WORKFLOW" 'sudo -n "$helper_target"'
forbidden "$WORKFLOW" 'aws ssm'
forbidden "$WORKFLOW" 'send-command'
forbidden "$WORKFLOW" 'configure-aws-credentials'
forbidden "$WORKFLOW" 'bukae-api-server'
forbidden "$WORKFLOW" 'bukae-ai-worker'

need "$HELPER" 'readonly STAGED_DIR=/var/tmp/bukae-monitoring-staged'
need "$HELPER" 'readonly MONITORING_DIR=/usr/local/lib/bukae/monitoring'
need "$HELPER" 'readonly COMPOSE_ENV=/etc/bukae-monitoring/compose.env'
need "$HELPER" 'stat -c '\''%u:%g:%a'\'' "$COMPOSE_ENV"'
need "$HELPER" 'docker compose --env-file "$COMPOSE_ENV" --project-name bukae-monitoring --file "$COMPOSE_FILE" up -d'
need "$HELPER" 'MONITORING_DEPLOY=PASS'
forbidden "$HELPER" 'bukae-api-server'
forbidden "$HELPER" 'bukae-ai-worker'
forbidden "$HELPER" 'temporal'

need "$SUDOERS" 'Cmnd_Alias BUKAE_MONITORING_DEPLOY = /usr/local/sbin/bukae-deploy-monitoring'
need "$SUDOERS" 'bukae-deploy ALL=(root) NOPASSWD: BUKAE_MONITORING_DEPLOY'
visudo -cf "$SUDOERS" >/dev/null || fail 'invalid sudoers syntax'

printf 'monitoring workflow contract check: PASS\n'
