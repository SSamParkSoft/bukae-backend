# JWT account state in Redis

## Scope and activation

This is an opt-in change to normal web Bearer authentication. The database remains
the authority for account status and the access-token revocation cutoff. JWT
signature, issuer, audience and timestamps are validated before account I/O.
Login/refresh rotation, logout semantics, business ownership checks, MCP and
administrator-cookie authentication retain their existing database boundaries.

`app.auth-state.enabled` defaults to `false`. The production API workflow reads
the repository variable `APP_AUTH_STATE_ENABLED` (also default `false`). Enabled
mode requires the coordinator and Redis store;
Redis errors never silently select the legacy DB validator.

| Property | Default | Purpose |
| --- | --- | --- |
| `app.auth-state.enabled` | `false` | Explicit deployment switch |
| `app.auth-state.max-concurrent-loads` | `4` | Per-process admission before cold-load/recovery JDBC acquisition |
| `app.auth-state.reconcile-delay-ms` | `1000` | Dedicated recovery scheduler delay |
| `app.auth-state.redis.host` | `localhost` | Redis host |
| `app.auth-state.redis.port` | `6379` | Redis port |
| `app.auth-state.redis.username` | empty | Dedicated ACL username |
| `app.auth-state.redis.password` | empty | Secret supplied outside source control |
| `app.auth-state.redis.ssl` | `false` | Enable TLS for non-local trusted deployment |
| `app.auth-state.redis.command-timeout` | `500ms` | Connect/command timeout, validated 1ms–5s |

Use a dedicated ACL credential restricted to `bukae:auth:state:*` and the commands
used by the adapter/scripts (`EVAL`, `INFO`, `SCAN`, `DEL`, hash operations, `PERSIST`,
`PEXPIRE`, plus required connection/authentication commands). Do not reuse the
standalone installer's administrative credential. Never expose the Redis port or
write a credential into logs or repository files.

The recovery executor is separate from existing scheduled business jobs. Cold
loads and recovery share a bounded admission semaphore; account fences are
nonblocking for these reads. The transaction timeout is 3 seconds, but this is
**not** a JDBC connection acquisition deadline. Hikari's configured connection
wait applies separately (30 seconds by default when not overridden); tune and
validate it against the deployment's latency budget before enabling.

## Runtime contract

- `READY` mirrors `ACTIVE`, `BANNED`, `WITHDRAWN`, or `NOT_FOUND` and the exact
  revocation `Instant`. A normal hit does not query the database.
- Missing state is loaded under a fresh database transaction and the existing
  account fence, then published only by the current Redis guard owner.
- `CHANGING`, Redis failure and unavailable DB admission produce HTTP503 with
  `Retry-After: 1`; definitive account/token denial is HTTP401. This avoids
  presenting an infrastructure failure as a refreshable login failure.
- Withdrawal and the internal ban service establish `CHANGING` while holding
  the account fence, before changing DB status. If pre-blocking is uncertain,
  the database transaction fails. There is no new ban HTTP endpoint.
- `CHANGING` is retained through commit, rollback or process failure. A bounded
  cursor scan retries it using a fresh transaction and DB projection under the
  same fence. It never republishes a captured entity from a completion callback.
- Ready records expire after five minutes; reads do not extend that TTL.
  `CHANGING` has no TTL: expiration must not turn an uncertain account into an
  allowed one. Pending recovery is persisted by Redis AOF; no new SQL schema is
  needed. Old-boot records, including non-expiring pending records, are atomically removed
  on lookup or bounded scan; a later request rebuilds state from the database.

Each Redis script checks the server's current `run_id` inside the atomic operation.
A retained AOF record from an earlier Redis process is treated as missing. A
publication also compares the unique guard nonce and requires an existing
`CHANGING` record; delayed writes cannot recreate missing keys or overwrite a
newer change. The adapter only scans its auth prefix and never removes feedback
queue records.

Every account status/cutoff writer must use the guarded mutation boundary.
Direct SQL updates, manual Redis restoration into a running process, and mixed
legacy/enabled application instances bypass that boundary and are unsupported
while serving cached authentication. Already authenticated in-flight requests
retain the existing business-level lifecycle fences; authentication does not
cancel work that passed its check earlier.

## Release and recovery

Before initial activation, verify Redis persistence, noeviction/memory headroom,
ACL permissions, finite timeouts and concurrency/failure tests. Coordinate all
account-state writers onto this implementation before enabling cached reads.
Do not serve mixed enabled and legacy writers against the same auth cache.

The existing API deployment lock serializes activation. Its fixed root helper
(`scripts/deploy-auth-state-on-runner.py`) provisions `bukae_auth` with only the
auth key prefix and required commands. The generated credential remains in
`/etc/bukae-redis/auth-password` and the root-only API runtime environment, never
in CI variables or logs. Existing Redis data, admin credentials and memory limits
are preserved; Redis is not restarted.

After preparation, the deployer stops and quarantines the old API before clearing
only `bukae:auth:state:*`. It then starts the new API and checks health, effective
configuration, ACL restrictions and HTTP authentication behavior. A failed
invalidation or verification uses the existing container rollback. Subsequent
re-enablement repeats the same stopped-writer cache cleanup. The retained old
container has its original environment even if the candidate runtime file differs.

HTTP probes never change real account state. A random nonexistent UUID tests
rejection and temporary-unavailability handling; only its temporary Redis key is
removed. An explicitly configured account-withdrawal canary, when present, is
used solely for read-only `/api/v1/users/me` requests. If absent, the helper reports
that positive authenticated smoke was unavailable rather than choosing a customer.
No token, profile body or account identifier is logged.

A Redis outage returns503 for cached authentication and blocks status mutations
that cannot establish their guard. After Redis process restart, old generation
records are ignored and bounded cold loads rebuild current database state.
Repeated recovery failures log a credential-free aggregate diagnostic; inspect
the Redis/DB availability and pending auth records without exposing credentials.
Do not delete pending guards merely to make authentication succeed.

Rollback means explicitly disabling cached authentication on **all** relevant
instances and returning to the authoritative DB path. Before re-enabling after
legacy-mode writes or restoring a Redis snapshot, invalidate the auth cache in a
controlled maintenance window (or restart Redis to establish a new boot
identity); do not resume cached reads of old projections. A Redis restart also
affects other consumers, so prefer a coordinated auth-only cleanup when Redis
has active feedback workloads. Never flush the entire Redis database.

## Verification

Run the regular unit suite plus `postgresTest` with Docker available. The
`postgresTest` worker uses a 2 GiB heap and a two-context Spring test cache so the
complete JPA fixture inventory does not exhaust the default 512 MiB worker. The auth
integration fixtures require real PostgreSQL and Redis, including retained-AOF
restart, delayed-publication fencing, HTTP503/401 behavior, and actual withdrawal
and login/refresh concurrency. Production activation and load capacity are
separate from local test results.
