#!/usr/bin/env bash
set -euo pipefail

readonly repo_root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd)"
readonly gate="${repo_root}/ops/lightsail/check-dispatchable-zero.sh"
readonly query="${repo_root}/ops/lightsail/check-dispatchable-zero.sql"

assert_contains() {
  local needle="$1" file="$2"
  grep -F -- "$needle" "$file" >/dev/null || {
    printf 'missing %s in %s\n' "$needle" "$file" >&2
    exit 1
  }
}

assert_contains "FROM public.project_workflow_outbox" "$query"
assert_contains "FROM public.reference_analysis_dispatches" "$query"
assert_contains "FROM public.common_reference_analysis_dispatches" "$query"
assert_contains "FROM public.reference_guide_generation_operations" "$query"
assert_contains "FROM public.credit_events" "$query"
assert_contains "START_RECOVERY_REQUIRED" "$query"
assert_contains "PARTIALLY_SETTLED" "$query"
assert_contains "--no-psqlrc -X -v ON_ERROR_STOP=1 -qAt" "$gate"
assert_contains "sslmode=require" "$gate"

work_dir="$(mktemp -d)"
trap 'rm -rf "$work_dir"' EXIT
mkdir -p "$work_dir/bin"
cat > "$work_dir/bin/psql" <<'EOF'
#!/usr/bin/env bash
case "${PSQL_FIXTURE:-zero}" in
  zero)
    printf '%s\n' \
      $'common_reference_analysis_dispatches\t0' \
      $'credit_events\t0' \
      $'project_workflow_outbox\t0' \
      $'reference_analysis_dispatches\t0' \
      $'reference_guide_generation_operations\t0'
    ;;
  nonzero)
    printf '%s\n' \
      $'common_reference_analysis_dispatches\t0' \
      $'credit_events\t0' \
      $'project_workflow_outbox\t1' \
      $'reference_analysis_dispatches\t0' \
      $'reference_guide_generation_operations\t0'
    ;;
  malformed) printf 'project_workflow_outbox\tnot-a-count\n' ;;
  failure) exit 9 ;;
esac
EOF
chmod 700 "$work_dir/bin/psql"

base_env=(
  PATH="$work_dir/bin:$PATH"
  POSTGRES_HOST=db.example.test
  POSTGRES_PORT=5432
  POSTGRES_DB=postgres
  POSTGRES_USER=readonly
  POSTGRES_PASSWORD=masked
)

env "${base_env[@]}" PSQL_FIXTURE=zero "$gate" >/dev/null
if env "${base_env[@]}" PSQL_FIXTURE=nonzero "$gate" >/dev/null 2>&1; then
  printf 'nonzero aggregate unexpectedly passed\n' >&2
  exit 1
fi
if env "${base_env[@]}" PSQL_FIXTURE=malformed "$gate" >/dev/null 2>&1; then
  printf 'malformed aggregate unexpectedly passed\n' >&2
  exit 1
fi
if env "${base_env[@]}" PSQL_FIXTURE=failure "$gate" >/dev/null 2>&1; then
  printf 'psql failure unexpectedly passed\n' >&2
  exit 1
fi
if env PATH="$work_dir/bin:$PATH" POSTGRES_HOST=db.example.test POSTGRES_PORT=5432 POSTGRES_DB=postgres POSTGRES_USER=readonly "$gate" >/dev/null 2>&1; then
  printf 'missing database input unexpectedly passed\n' >&2
  exit 1
fi

printf 'lightsail runtime gates passed\n'
