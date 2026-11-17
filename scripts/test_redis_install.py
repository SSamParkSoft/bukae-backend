#!/usr/bin/env python3
"""Focused security, preflight and failure-preservation installer regressions."""
import importlib.util
import os
from pathlib import Path
import stat
import tempfile
import sys
from types import SimpleNamespace
import unittest
from unittest.mock import patch

spec = importlib.util.spec_from_file_location("redis_install", Path(__file__).with_name("deploy-redis-on-runner.py"))
install = importlib.util.module_from_spec(spec)
spec.loader.exec_module(install)


class InstallContracts(unittest.TestCase):
    @unittest.skipUnless(sys.platform.startswith("linux") and os.geteuid() == 0, "actual Ubuntu root lock check runs in CI")
    def test_real_linux_shared_lock_and_contention(self):
        with install.deployment_lock():
            with self.assertRaisesRegex(install.DeployError, "another deployment"):
                install.deployment_lock()

    def test_readiness_retries_loading_and_connection_failure(self):
        with patch.object(install, "cli", side_effect=[install.DeployError("connection"), "LOADING", "PONG"]) as cli, \
                patch.object(install.time, "sleep"):
            install.wait_ready("secret")
            self.assertEqual(cli.call_count, 3)

    def test_restart_waits_before_reading_persistence_probe(self):
        events = []
        stored = {}
        runtime = {"HostConfig": {"Memory": install.MEMORY, "MemorySwap": install.MEMORY,
                   "ReadonlyRootfs": True, "PortBindings": {"6379/tcp": [{"HostIp": "127.0.0.1", "HostPort": "6379"}]}},
                   "Mounts": [{"Destination": "/data", "Source": str(install.DATA)}]}
        settings = {"maxmemory": str(install.MAXMEMORY), "maxmemory-policy": "noeviction",
                    "appendonly": "yes", "appendfsync": "always"}
        def cli(password, command, *args):
            if command == "CONFIG":
                return args[1] + "\n" + settings[args[1]]
            if command == "INFO":
                return "aof_last_write_status:ok"
            if command == "SET":
                stored[args[0]] = args[1]
                return "OK"
            if command == "GET":
                events.append("get")
                return stored[args[0]]
            return "1"
        def run(*args):
            if args[1] == "restart":
                events.append("restart")
            return "NOAUTH Authentication required."
        with patch.object(install, "cli", side_effect=cli), patch.object(install, "run", side_effect=run), \
                patch.object(install, "inspect", return_value=runtime), \
                patch.object(install, "wait_ready", side_effect=lambda password: events.append("ready")):
            install.verify("secret")
        self.assertEqual(events, ["ready", "restart", "ready", "get"])

    def test_root_paths_reject_links_wrong_owner_and_writable_ancestors(self):
        path = Path("/etc/bukae-redis/password")
        for bad in [SimpleNamespace(st_mode=stat.S_IFLNK | 0o777, st_uid=0),
                    SimpleNamespace(st_mode=stat.S_IFREG | 0o600, st_uid=1000),
                    SimpleNamespace(st_mode=stat.S_IFDIR | 0o777, st_uid=0)]:
            with self.subTest(bad=bad), patch.object(Path, "exists", return_value=True), \
                    patch.object(Path, "lstat", return_value=bad):
                with self.assertRaises(install.DeployError):
                    install.safe_path(path)

    def test_credentials_preserved_and_acl_contains_only_hash(self):
        with tempfile.TemporaryDirectory() as directory, patch.object(install, "BASE", Path(directory)), \
                patch.object(install, "safe_path"):
            password = install.credentials()
            self.assertEqual(install.credentials(), password)
            self.assertEqual((Path(directory) / "password").stat().st_mode & 0o777, 0o600)
            release = install.configuration(password)
            acl = (release / "users.acl").read_text()
            self.assertNotIn(password, acl)
            self.assertIn("user default off", acl)
            self.assertIn(install.hashlib.sha256(password.encode()).hexdigest(), acl)

    def test_preflight_refuses_memory_disk_port_and_existing_uncredentialed_data(self):
        with tempfile.TemporaryDirectory() as directory, \
                patch.object(install, "BASE", Path(directory) / "config"), \
                patch.object(install, "DATA", Path(directory) / "data"), \
                patch.object(install, "safe_path"), patch.object(install, "run"), \
                patch.object(install.socket, "socket") as sock, \
                patch.object(Path, "read_text", return_value="MemAvailable: 1048576 kB\n") as memory, \
                patch.object(install.shutil, "disk_usage", return_value=SimpleNamespace(free=2 * 1024 ** 3)) as disk:
            install.preflight(None)
            memory.return_value = "MemAvailable: 1024 kB\n"
            with self.assertRaisesRegex(install.DeployError, "memory"):
                install.preflight(None)
            memory.return_value = "MemAvailable: 1048576 kB\n"
            disk.return_value.free = 1
            with self.assertRaisesRegex(install.DeployError, "disk"):
                install.preflight(None)
            disk.return_value.free = 2 * 1024 ** 3
            sock.return_value.__enter__.return_value.bind.side_effect = OSError()
            with self.assertRaisesRegex(install.DeployError, "port"):
                install.preflight(None)
            sock.return_value.__enter__.return_value.bind.side_effect = None
            install.DATA.mkdir()
            (install.DATA / "appendonly.aof").write_text("preserve")
            with self.assertRaisesRegex(install.DeployError, "without credentials"):
                install.preflight(None)

    def test_rerun_validates_without_restarting_or_replacing(self):
        old = {"State": {"Running": True}}
        with patch.object(install, "inspect", return_value=old), patch.object(install, "preflight"), \
                patch.object(install, "credentials", return_value="secret"), \
                patch.object(install, "verify") as verify, patch.object(install, "start") as start, \
                patch.object(install, "run") as run:
            install.deploy()
            verify.assert_called_once_with("secret", restart_probe=False)
            start.assert_not_called()
            run.assert_not_called()

    def test_failed_new_install_removes_only_new_container_preserving_files(self):
        with tempfile.TemporaryDirectory() as directory:
            sentinel = Path(directory) / "data"
            sentinel.write_text("must survive")
            failed = {"Config": {"Labels": {"com.bukae.service": "redis"}}}
            with patch.object(install, "inspect", side_effect=[None, failed]), \
                    patch.object(install, "preflight"), patch.object(install, "credentials", return_value="secret"), \
                    patch.object(install, "initialize_data"), patch.object(install, "configuration", return_value=Path(directory)), \
                    patch.object(install, "start"), patch.object(install, "verify", side_effect=install.DeployError("probe failed")), \
                    patch.object(install, "run") as run:
                with self.assertRaises(install.DeployError):
                    install.deploy()
                self.assertEqual(sentinel.read_text(), "must survive")
                self.assertEqual(run.call_args_list[-1].args, ("docker", "rm", "-f", "bukae-redis"))

    def test_unmanaged_container_not_deleted_on_failure(self):
        failed = {"Config": {"Labels": {}}}
        with patch.object(install, "inspect", side_effect=[None, failed]), patch.object(install, "preflight"), \
                patch.object(install, "credentials", return_value="secret"), patch.object(install, "initialize_data"), \
                patch.object(install, "configuration"), patch.object(install, "start", side_effect=install.DeployError("failed")), \
                patch.object(install, "run") as run:
            with self.assertRaisesRegex(install.DeployError, "unmanaged"):
                install.deploy()
            self.assertFalse(any(call.args[:3] == ("docker", "rm", "-f") for call in run.call_args_list))


if __name__ == "__main__":
    unittest.main()
