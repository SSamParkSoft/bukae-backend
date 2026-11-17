#!/usr/bin/env python3
"""Root-only, fixed Redis installation. Never accepts paths or credentials from CI."""
import fcntl
import hashlib
import json
import os
from pathlib import Path
import re
import secrets
import shutil
import socket
import stat
import subprocess
import sys
import time

IMAGE = "redis:8.2.11-alpine@sha256:da23c2478319ceb4903857d77a2fd7aa5137d9e9d4c8165dafbacedac6403e95"
NAME = "bukae-redis"
LABEL = "com.bukae.service=redis"
BASE = Path("/etc/bukae-redis")
DATA = Path("/var/lib/bukae-redis")
MEMORY = 256 * 1024 * 1024
MAXMEMORY = 64 * 1024 * 1024


class DeployError(RuntimeError):
    """A fixed, safe diagnostic with no external output or credentials."""


def require(condition, reason):
    if not condition:
        raise DeployError(reason)


def run(*args, input=None):
    # Capture Docker/Redis errors: neither subprocess output nor secrets enter CI logs.
    result = subprocess.run(args, input=input, text=True, capture_output=True, timeout=120)
    require(result.returncode == 0, "command failed: " + args[0])
    return result.stdout.strip()


def safe_path(path, uid=0, mode=None):
    """Reject links and writable ancestors before root accesses persistent paths."""
    for item in [*reversed(path.parents), path]:
        if not item.exists() and not item.is_symlink():
            continue
        info = item.lstat()
        require(not stat.S_ISLNK(info.st_mode), "symlink path rejected")
        expected_uid = uid if item == path else 0
        require(info.st_uid == expected_uid, "unexpected path owner")
        require(not info.st_mode & 0o022, "writable persistent path rejected")
        if item == path and mode is not None:
            require(stat.S_IMODE(info.st_mode) == mode, "unexpected path mode")


def inspect(name):
    result = subprocess.run(["docker", "container", "inspect", name], capture_output=True, text=True, timeout=30)
    if result.returncode:
        # A failed daemon query must not be interpreted as an absent container.
        run("docker", "info", "--format", "{{.ServerVersion}}")
        require("No such" in result.stderr, "container inspection failed")
        return None
    return json.loads(result.stdout)[0]


def managed(container):
    require(container["Config"]["Labels"].get("com.bukae.service") == "redis", "unmanaged container")


def preflight(old):
    require(re.fullmatch(r"redis:8\.2\.11-alpine@sha256:[0-9a-f]{64}", IMAGE), "image must be pinned")
    run("docker", "info", "--format", "{{.ServerVersion}}")
    safe_path(BASE)
    safe_path(DATA, 999 if DATA.exists() else 0)
    require(not BASE.exists() or BASE.is_dir(), "config path is not directory")
    require(not DATA.exists() or DATA.is_dir(), "data path is not directory")
    if old:
        managed(old)
        require(old["Config"]["Image"] == IMAGE, "existing image differs; migration requires review")
        require((BASE / "password").is_file(), "existing container without credentials")
    else:
        with socket.socket() as probe:
            try:
                probe.bind(("0.0.0.0", 6379))
            except OSError:
                raise DeployError("port 6379 unavailable") from None
    meminfo = dict(line.split(":", 1) for line in Path("/proc/meminfo").read_text().splitlines())
    require(int(meminfo["MemAvailable"].split()[0]) >= 384 * 1024, "available memory below 384MiB")
    require(shutil.disk_usage("/var/lib").free >= 1024 ** 3, "free disk below 1GiB")
    if DATA.exists() and not (BASE / "password").exists():
        require(not any(DATA.iterdir()), "existing data without credentials")


def credentials():
    BASE.mkdir(mode=0o700, exist_ok=True)
    safe_path(BASE, mode=0o700)
    password_path = BASE / "password"
    if password_path.exists() or password_path.is_symlink():
        safe_path(password_path, mode=0o600)
        require(password_path.is_file(), "credential is not regular file")
        password = password_path.read_text().strip()
        require(re.fullmatch(r"[0-9a-f]{64}", password), "invalid saved credential")
        return password
    password = secrets.token_hex(32)
    # Exclusive creation prevents silently rotating a credential during reruns.
    fd = os.open(password_path, os.O_WRONLY | os.O_CREAT | os.O_EXCL | os.O_NOFOLLOW, 0o600)
    with os.fdopen(fd, "w") as stream:
        stream.write(password + "\n")
        stream.flush()
        os.fsync(stream.fileno())
    return password


def configuration(password):
    release = BASE / ("release-" + secrets.token_hex(8))
    release.mkdir(mode=0o755)
    files = {
        "redis.conf": "bind 0.0.0.0\nprotected-mode yes\nport 6379\ndir /data\naclfile /etc/redis/users.acl\nmaxmemory 64mb\nmaxmemory-policy noeviction\nappendonly yes\nappendfsync always\nno-appendfsync-on-rewrite no\naof-load-truncated no\nsave \"\"\nlogfile \"\"\n",
        "users.acl": "user default off\nuser bukae on #" + hashlib.sha256(password.encode()).hexdigest() + " ~* &* +@all\n",
    }
    for filename, content in files.items():
        (release / filename).write_text(content)
        (release / filename).chmod(0o444)
    # Mount individual files; root-only parent keeps host credentials private.
    return release


def start(release):
    run("docker", "run", "-d", "--name", NAME, "--label", LABEL,
        "--restart", "unless-stopped", "--memory", str(MEMORY), "--memory-swap", str(MEMORY),
        "--cpus", "0.5", "--pids-limit", "100", "--user", "999:999", "--read-only",
        "--cap-drop", "ALL", "--security-opt", "no-new-privileges:true",
        "--log-opt", "max-size=10m", "--log-opt", "max-file=3",
        "-p", "127.0.0.1:6379:6379",
        "--mount", f"type=bind,src={DATA},dst=/data",
        "--mount", f"type=bind,src={release / 'redis.conf'},dst=/etc/redis/redis.conf,readonly",
        "--mount", f"type=bind,src={release / 'users.acl'},dst=/etc/redis/users.acl,readonly",
        IMAGE, "redis-server", "/etc/redis/redis.conf")


def cli(password, *args):
    # Secret travels on stdin, never Docker arguments, labels, environment config or logs.
    return run("docker", "exec", "-i", NAME, "sh", "-c",
               'IFS= read -r REDISCLI_AUTH; export REDISCLI_AUTH; exec redis-cli --no-auth-warning --raw --user bukae "$@"',
               "sh", *args, input=password + "\n")


def wait_ready(password):
    for _ in range(30):
        try:
            if cli(password, "PING") == "PONG":
                break
        except RuntimeError:
            pass
        time.sleep(1)
    else:
        raise DeployError("Redis readiness failed")


def verify(password, restart_probe=True):
    wait_ready(password)
    denied = run("docker", "exec", NAME, "redis-cli", "--raw", "PING")
    require("NOAUTH" in denied, "unauthenticated access accepted")
    for key, value in [("maxmemory", str(MAXMEMORY)), ("maxmemory-policy", "noeviction"),
                       ("appendonly", "yes"), ("appendfsync", "always")]:
        require(cli(password, "CONFIG", "GET", key).splitlines() == [key, value], "Redis config mismatch")
    runtime = inspect(NAME)
    require(runtime["HostConfig"]["Memory"] == MEMORY, "container memory mismatch")
    require(runtime["HostConfig"]["MemorySwap"] == MEMORY, "container swap mismatch")
    require(runtime["HostConfig"]["PortBindings"] == {"6379/tcp": [{"HostIp": "127.0.0.1", "HostPort": "6379"}]}, "port binding mismatch")
    require(runtime["HostConfig"]["ReadonlyRootfs"], "container root writable")
    mounts = [mount for mount in runtime["Mounts"] if mount["Destination"] == "/data"]
    require(len(mounts) == 1 and mounts[0]["Source"] == str(DATA), "data mount mismatch")
    require("aof_last_write_status:ok" in cli(password, "INFO", "persistence"), "AOF write unhealthy")
    if not restart_probe:
        return
    # First installation alone restarts Redis; reruns cannot interrupt a live queue.
    probe = "bukae:install-probe:" + secrets.token_hex(16)
    value = secrets.token_hex(16)
    try:
        require(cli(password, "SET", probe, value, "EX", "300") == "OK", "probe write failed")
        run("docker", "restart", NAME)
        wait_ready(password)
        require(cli(password, "GET", probe) == value, "AOF restart recovery failed")
    except Exception:
        # Cleanup cannot replace the primary failure; the unique probe also expires.
        try:
            cli(password, "DEL", probe)
        except Exception:
            pass
        raise
    else:
        cli(password, "DEL", probe)


def initialize_data():
    DATA.mkdir(mode=0o700, exist_ok=True)
    if not any(DATA.iterdir()):
        os.chown(DATA, 999, 999)
        DATA.chmod(0o700)
    require(DATA.stat().st_uid == 999, "unexpected data owner")


def deploy():
    old = inspect(NAME)
    preflight(old)
    password = credentials()
    if old:
        require(old["State"]["Running"], "existing container stopped; operator recovery required")
        verify(password, restart_probe=False)
        return
    initialize_data()
    release = configuration(password)
    run("docker", "pull", IMAGE)
    try:
        start(release)
        verify(password)
    except Exception:
        failed = inspect(NAME)
        if failed:
            managed(failed)
            run("docker", "rm", "-f", NAME)
        # Data, credential and release files survive failure for operator recovery.
        raise


def deployment_lock():
    """Open the shared API lock without trusting files in Ubuntu's sticky /run/lock."""
    # /var/lock is a distro symlink; resolve this known ancestor before validating it.
    lock_dir = Path("/var/lock").resolve(strict=True)
    safe_path(lock_dir.parent)
    info = lock_dir.lstat()
    require(stat.S_ISDIR(info.st_mode) and info.st_uid == 0, "unsafe lock directory")
    require(not info.st_mode & 0o022 or info.st_mode & stat.S_ISVTX, "unsafe writable lock directory")
    fd = os.open(lock_dir / "bukae-deploy.lock", os.O_CREAT | os.O_RDWR | os.O_NOFOLLOW, 0o600)
    lock = os.fdopen(fd, "w")
    info = os.fstat(fd)
    try:
        require(info.st_uid == 0 and stat.S_ISREG(info.st_mode) and info.st_nlink == 1
                and not info.st_mode & 0o022, "unsafe lock file")
        try:
            fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError:
            raise DeployError("another deployment owns shared lock") from None
        return lock
    except Exception:
        lock.close()
        raise


def main():
    require(os.geteuid() == 0 and len(sys.argv) == 1, "root with no arguments required")
    os.umask(0o077)
    with deployment_lock():
        deploy()
    print("REDIS_DEPLOY=PASS auth=required memory=256MiB maxmemory=64MiB aof=always")


if __name__ == "__main__":
    try:
        main()
    except DeployError as error:
        print("REDIS_DEPLOY=FAIL reason=" + str(error), file=sys.stderr)
        sys.exit(1)
    except Exception:
        # Do not stringify exceptions: external tools can include sensitive output.
        print("REDIS_DEPLOY=FAIL (data and credentials preserved; inspect host state)", file=sys.stderr)
        sys.exit(1)
