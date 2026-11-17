#!/usr/bin/env python3
"""Real Redis integration with isolated disposable container/data and random host port."""
import importlib.util
import json
import os
from pathlib import Path
import secrets
import subprocess
import tempfile
from unittest.mock import patch

spec = importlib.util.spec_from_file_location("redis_install", Path(__file__).with_name("deploy-redis-on-runner.py"))
install = importlib.util.module_from_spec(spec)
spec.loader.exec_module(install)


def main():
    install.run("docker", "info", "--format", "{{.ServerVersion}}")
    # Hosted CI pulls if necessary; local verification can reuse the exact pinned image.
    result = subprocess.run(["docker", "image", "inspect", install.IMAGE], capture_output=True)
    if result.returncode:
        install.run("docker", "pull", install.IMAGE)
    with tempfile.TemporaryDirectory(prefix="bukae-redis-test-") as directory:
        base = Path(directory)
        data = base / "data"
        data.mkdir(mode=0o777)
        data.chmod(0o777)  # Disposable fixture only: Redis UID 999 needs to create its AOF.
        name = "bukae-redis-test-" + secrets.token_hex(8)
        password = secrets.token_hex(32)
        with patch.object(install, "BASE", base), patch.object(install, "DATA", data), patch.object(install, "NAME", name):
            release = install.configuration(password)
            # Exercise the production run arguments, changing only the isolated host port.
            real_run = install.run
            def test_run(*args, **kwargs):
                args = tuple("127.0.0.1::6379" if arg == "127.0.0.1:6379:6379" else arg for arg in args)
                return real_run(*args, **kwargs)
            try:
                with patch.object(install, "run", side_effect=test_run):
                    install.start(release)
                # Preserve all runtime checks, substituting only the intentionally random binding.
                real_inspect = install.inspect
                def test_inspect(container):
                    runtime = real_inspect(container)
                    bindings = runtime["HostConfig"]["PortBindings"]["6379/tcp"]
                    assert bindings[0]["HostIp"] == "127.0.0.1"
                    runtime["HostConfig"]["PortBindings"]["6379/tcp"][0]["HostPort"] = "6379"
                    return runtime
                with patch.object(install, "inspect", side_effect=test_inspect):
                    install.verify(password)
                    install.verify(password, restart_probe=False)
                assert "redis_version:8.2.11" in install.cli(password, "INFO", "server")
                assert install.run("docker", "exec", name, "id", "-u") == "999"
                assert not install.cli(password, "KEYS", "bukae:install-probe:*")
                # Password never appears in Docker's persistent metadata or argv.
                assert password not in real_run("docker", "inspect", name)
                print("Redis Docker integration PASS: auth, limits, AOF restart, cleanup, UID999, secret isolation")
            finally:
                subprocess.run(["docker", "rm", "-f", name], capture_output=True, timeout=30)
                # Linux CI needs the image's UID to remove its own disposable AOF files.
                subprocess.run(["docker", "run", "--rm", "--user", "0:0", "--mount", f"type=bind,src={data},dst=/data",
                                install.IMAGE, "sh", "-c", "rm -rf /data/appendonlydir"], capture_output=True, timeout=30)


if __name__ == "__main__":
    main()
