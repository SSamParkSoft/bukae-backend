#!/usr/bin/env bash
set -euo pipefail
set +x

readonly script_dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
readonly query_file="${script_dir}/check-dispatchable-zero.sql"
readonly expected_zero_output=$'common_reference_analysis_dispatches\t0\ncredit_events\t0\nproject_workflow_outbox\t0\nreference_analysis_dispatches\t0\nreference_guide_generation_operations\t0'

for name in POSTGRES_HOST POSTGRES_PORT POSTGRES_DB POSTGRES_USER POSTGRES_PASSWORD; do
  if [[ -z "${!name:-}" ]]; then
    printf 'dispatchable-zero gate blocked: required database input %s is empty\n' "$name" >&2
    exit 1
  fi
done

if [[ ! -r "$query_file" ]]; then
  printf 'dispatchable-zero gate blocked: query file is unavailable\n' >&2
  exit 1
fi

query_output="$(mktemp)"
trap 'rm -f "$query_output"' EXIT
if ! PGPASSWORD="$POSTGRES_PASSWORD" PGCONNECT_TIMEOUT=10 \
  psql --no-psqlrc -X -v ON_ERROR_STOP=1 -qAt -F $'\t' \
    "host=$POSTGRES_HOST port=$POSTGRES_PORT dbname=$POSTGRES_DB user=$POSTGRES_USER sslmode=require" \
    -f "$query_file" >"$query_output"; then
  printf 'dispatchable-zero gate blocked: aggregate query failed\n' >&2
  exit 1
fi
actual_output="$(<"$query_output")"
if [[ "$actual_output" != "$expected_zero_output" ]]; then
  printf 'dispatchable-zero gate blocked: stale durable work exists or aggregate output is malformed\n' >&2
  exit 1
fi

printf 'dispatchable-zero gate passed\n'
