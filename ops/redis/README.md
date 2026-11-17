# Standalone Redis

`Deploy Redis` validates pull requests on GitHub-hosted runners. Main pushes and
manual dispatches from main install through the existing production runner.
No SSH or external Redis port is required.

Redis 8.2.11 Alpine is pinned to its official multi-platform image digest.
The root helper has no arguments and uses the API deployment lock. It requires
384 MiB available host memory, 1 GiB free disk and an unused port 6379 before
first installation. Existing workload limits remain unchanged.

- Container: `bukae-redis`, 256 MiB RAM, no swap allowance, 0.5 CPU.
- Publish: `127.0.0.1:6379` only. No external firewall opening.
- Redis: 64 MiB maxmemory, `noeviction`, AOF `appendfsync always`.
- Persistent data: `/var/lib/bukae-redis`, UID/GID 999, mode 0700.
- Root-only operator credential: `/etc/bukae-redis/password`, mode 0600.
  The `bukae` ACL user is an installation/admin identity with full Redis commands;
  product credentials and least-privilege ACLs require their own approved design.
  Only its hash enters the container ACL; the default user is disabled.

First installation checks unauthenticated rejection, authenticated PING, runtime
limits, Redis settings and a uniquely named expiring probe across restart, then
deletes that probe. Subsequent runs validate without restarting or replacing a
running container. A stopped container or different image requires operator
review. Automated image upgrades or data migrations are outside this installer.

On failed first installation, only its labelled new container is removed.
Data, credentials and immutable configuration files are retained. Never delete
these paths to retry an installation. Unknown data without its credential,
unsafe paths, occupied ports and unexpected ownership fail before startup.
Host/disk loss remains a single-host failure risk; AOF is not a backup or HA.

Checks: `python3 scripts/test_redis_install.py` and
`python3 scripts/test_redis_docker.py` (requires a working Docker daemon).
