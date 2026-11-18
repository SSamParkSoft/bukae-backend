#!/usr/bin/env python3
"""Focused activation safety contracts; optional real Redis check uses an isolated container."""
import hashlib
import importlib.util
import json
import os
from pathlib import Path
import secrets
import stat
import subprocess
import tempfile
from types import SimpleNamespace
import unittest
from unittest.mock import patch

spec = importlib.util.spec_from_file_location('auth_deploy', Path(__file__).with_name('deploy-auth-state-on-runner.py'))
auth = importlib.util.module_from_spec(spec)
spec.loader.exec_module(auth)


class DeployContracts(unittest.TestCase):
    def test_paths_reject_symlink_wrong_owner_writable_or_hardlinked_file(self):
        path = Path('/etc/bukae-redis/password')
        for mode, uid, links in [(stat.S_IFLNK | 0o777, 0, 1), (stat.S_IFREG | 0o600, 1000, 1),
                                 (stat.S_IFREG | 0o666, 0, 1), (stat.S_IFREG | 0o600, 0, 2)]:
            with self.subTest(mode=mode, uid=uid, links=links), patch.object(Path, 'lstat', return_value=
                    SimpleNamespace(st_mode=mode, st_uid=uid, st_nlink=links)):
                with self.assertRaises(auth.DeployError):
                    auth.secure_path(path, 0o600)

    def test_only_fixed_builder_symlink_is_accepted(self):
        root_link = SimpleNamespace(st_mode=stat.S_IFLNK | 0o777, st_uid=0)
        with patch.object(Path, 'lstat', return_value=root_link), patch.object(auth, 'secure_path') as secure:
            for bad in ['/tmp/secret', '/etc/bukae-api-server/../../etc/shadow', '/etc/bukae-api-server/runtime.env']:
                with self.subTest(target=bad), patch.object(os, 'readlink', return_value=bad):
                    with self.assertRaises(auth.DeployError):
                        auth.api_env_path()
            with patch.object(os, 'readlink', return_value='/etc/bukae-api-server/.runtime.env.Abc123'):
                self.assertEqual(auth.api_env_path(), Path('/etc/bukae-api-server/.runtime.env.Abc123'))
            secure.assert_called_once_with(Path('/etc/bukae-api-server/.runtime.env.Abc123'), 0o600)
        with patch.object(Path, 'lstat', return_value=SimpleNamespace(st_mode=stat.S_IFLNK | 0o777, st_uid=1000)):
            with self.assertRaises(auth.DeployError):
                auth.api_env_path()

    def test_persistent_secret_is_reused_without_rotation(self):
        with tempfile.TemporaryDirectory() as directory, patch.object(auth, 'BASE', Path(directory)), \
                patch.object(auth, 'secure_path'):
            first = auth.saved_secret('auth-password', create=True)
            inode = (Path(directory) / 'auth-password').stat().st_ino
            self.assertEqual(first, auth.saved_secret('auth-password', create=True))
            self.assertEqual(inode, (Path(directory) / 'auth-password').stat().st_ino)
            self.assertEqual((Path(directory) / 'auth-password').stat().st_mode & 0o777, 0o600)

    def test_acl_requires_disabled_default_expected_admin_and_app_hash(self):
        admin, app = 'a' * 64, 'b' * 64
        records = auth.acl_records(['user default off', 'user bukae on #' + hashlib.sha256(admin.encode()).hexdigest() + ' ~* +@all'])
        auth.validate_acl(records, admin, app)
        rules = auth.app_rules(app)
        self.assertNotIn(app, ' '.join(rules))
        self.assertEqual(set(x for x in rules if x.startswith('+')), {'+' + x for x in auth.COMMANDS})
        self.assertIn('~bukae:auth:state:*', rules)
        self.assertNotIn('+@all', rules)
        records[auth.USER] = ['on', '#wrong']
        with self.assertRaisesRegex(auth.DeployError, 'credential mismatch'):
            auth.validate_acl(records, admin, app)
        del records[auth.USER]
        records['default'] = ['on']
        with self.assertRaisesRegex(auth.DeployError, 'default'):
            auth.validate_acl(records, admin, app)

    def test_env_merge_idempotent_no_duplicates_and_requires_explicit_flag(self):
        content = 'EXISTING=preserved\nAPP_AUTH_STATE_ENABLED=true\nAPP_AUTH_STATE_REDIS_PASSWORD=old\n'
        merged = auth.merge_env(content, 'c' * 64)
        self.assertEqual(auth.merge_env(merged, 'c' * 64), merged)
        values = auth.env_values(merged)
        self.assertEqual(values['EXISTING'], 'preserved')
        self.assertEqual(values['APP_AUTH_STATE_REDIS_PASSWORD'], 'c' * 64)
        for bad in ['APP_AUTH_STATE_ENABLED=false\n', 'EXISTING=value\n', 'A=1\nA=2\n']:
            with self.subTest(content=bad), self.assertRaises(auth.DeployError):
                auth.merge_env(bad, 'c' * 64)

    def test_in_place_acl_write_preserves_inode_and_other_records(self):
        with tempfile.TemporaryDirectory() as directory, patch.object(auth, 'secure_path'):
            path = Path(directory) / 'users.acl'
            path.write_text('old')
            path.chmod(0o600)
            inode = path.stat().st_ino
            real = os.fstat
            with patch.object(os, 'fstat', wraps=real) as info:
                # Local fixture may be nonroot; production requires root-owned open descriptor.
                def owned(fd):
                    result = real(fd)
                    return SimpleNamespace(st_uid=0, st_nlink=result.st_nlink, st_mode=result.st_mode)
                info.side_effect = owned
                auth.write_in_place(path, 'user other off\n', 0o600)
            self.assertEqual(path.stat().st_ino, inode)
            self.assertEqual(path.read_text(), 'user other off\n')

    def test_prepare_preserves_other_acl_entries_and_is_idempotent(self):
        admin, app = 'a' * 64, 'b' * 64
        original = ['user default off', 'user bukae on #' + hashlib.sha256(admin.encode()).hexdigest() + ' ~* +@all',
                    'user feedback_reader off ~feedback:* +get']
        disk = '\n'.join(original) + '\n'
        environment = 'APP_AUTH_STATE_ENABLED=true\nEXISTING=preserve\n'
        target, acl = Path('/safe/runtime'), Path('/safe/users.acl')
        for _ in range(2):
            def read(path, mode):
                return environment if path == target else disk
            def redis(password, *args):
                return disk.splitlines() if args == ('ACL', 'LIST') else 'OK'
            with patch.object(auth, 'api_env_path', return_value=target), patch.object(auth, 'read_file', side_effect=read), \
                    patch.object(auth, 'saved_secret', side_effect=lambda name, **kw: admin if name == 'password' else app), \
                    patch.object(auth, 'redis_preflight', return_value=acl), patch.object(auth, 'redis', side_effect=redis), \
                    patch.object(auth, 'probe'), patch.object(auth, 'write_in_place') as write:
                auth.prepare()
                acl_write, env_write = write.call_args_list
                disk, environment = acl_write.args[1], env_write.args[1]
                self.assertEqual(sum(line.startswith('user bukae_auth ') for line in disk.splitlines()), 1)
                self.assertIn(original[2], disk)
                self.assertIn('EXISTING=preserve', environment)
                self.assertNotIn(app, disk)

    def test_redis_password_and_acl_hash_travel_only_on_stdin(self):
        with patch.object(auth, 'run', return_value='"OK"') as run:
            auth.redis('secret-password', 'ACL', 'SETUSER', auth.USER, '#private-hash')
        arguments = run.call_args.args
        self.assertNotIn('secret-password', ' '.join(arguments))
        self.assertNotIn('private-hash', ' '.join(arguments))
        self.assertIn('secret-password\n', run.call_args.kwargs['input'])
        self.assertIn('#private-hash', run.call_args.kwargs['input'])

    def test_feedback_acl_append_is_idempotent_and_preserves_auth_bytes(self):
        admin, feedback = 'a' * 64, 'c' * 64
        disk = ('user default off\n' + 'user bukae on #' + hashlib.sha256(admin.encode()).hexdigest()
                + ' ~* +@all\n' + 'user bukae_auth on ~bukae:auth:state:* +ping\n')
        rules = auth.feedback_rules(feedback)
        real_fstat = os.fstat

        def root_owned(fd):
            result = real_fstat(fd)
            return SimpleNamespace(st_uid=0, st_nlink=result.st_nlink, st_mode=result.st_mode, st_size=result.st_size)

        with tempfile.TemporaryDirectory() as directory, patch.object(auth, 'secure_path'), \
                patch.object(os, 'fstat', side_effect=root_owned):
            path = Path(directory) / 'users.acl'
            path.write_text(disk)
            inode = path.stat().st_ino
            auth.persist_feedback_acl(path, disk, rules)
            persisted = path.read_text()
            auth.persist_feedback_acl(path, persisted, rules)
            self.assertEqual(path.stat().st_ino, inode)
            self.assertEqual(path.read_text(), disk + 'user bukae_feedback ' + ' '.join(rules) + '\n')
            self.assertNotIn(feedback, persisted)
            with self.assertRaisesRegex(auth.DeployError, 'feedback ACL differs'):
                auth.persist_feedback_acl(path, persisted, auth.feedback_rules('d' * 64))
            self.assertEqual(path.read_text(), persisted)

    def test_feedback_prepare_requires_explicit_opt_in_and_only_merges_its_env(self):
        admin, app = 'a' * 64, 'b' * 64
        disk = 'user default off\nuser bukae on #' + hashlib.sha256(admin.encode()).hexdigest() + ' ~* +@all\n'
        preserved = 'APP_AUTH_STATE_ENABLED=true\nAPP_AUTH_STATE_REDIS_PASSWORD=preserved\n'
        target, acl = Path('/safe/runtime'), Path('/safe/users.acl')
        with patch.object(auth, 'api_env_path', return_value=target), \
                patch.object(auth, 'saved_secret', side_effect=[admin, app]) as saved, \
                patch.object(auth, 'redis_preflight', return_value=acl), \
                patch.object(auth, 'redis', side_effect=[disk.splitlines(), 'OK']) as redis, \
                patch.object(auth, 'persist_feedback_acl') as persist, \
                patch.object(auth, 'probe_feedback') as probe, patch.object(auth, 'write_in_place') as write:
            with patch.object(auth, 'read_file', return_value=preserved + 'APP_FEEDBACK_ENABLED=false\n'):
                with self.assertRaisesRegex(auth.DeployError, 'activation flag missing'):
                    auth.feedback_prepare()
                saved.assert_not_called()
            with patch.object(auth, 'read_file', return_value='APP_FEEDBACK_ENABLED=true\n'):
                with self.assertRaisesRegex(auth.DeployError, 'requires Redis auth state'):
                    auth.feedback_prepare()
                saved.assert_not_called()
            with patch.object(auth, 'read_file', side_effect=[preserved + 'APP_FEEDBACK_ENABLED=true\n', disk]):
                auth.feedback_prepare()
            self.assertEqual(saved.call_args.args, ('feedback-password',))
            self.assertEqual(saved.call_args.kwargs, {'create': True})
            self.assertEqual(redis.call_args.args, (admin, 'ACL', 'SETUSER', auth.FEEDBACK_USER, *auth.feedback_rules(app)))
            persist.assert_called_once_with(acl, disk, auth.feedback_rules(app))
            probe.assert_called_once_with(admin, app)
            env = auth.env_values(write.call_args.args[1])
            self.assertEqual(env, auth.env_values(preserved) | auth.feedback_env(app))

    def test_invalidation_deletes_only_auth_prefix_and_requires_api_stopped(self):
        calls = []
        def redis(password, *args):
            calls.append(args)
            if args[0] == 'SCAN':
                return ['0', [auth.PREFIX + 'one', auth.PREFIX + 'two']]
            return 2
        with patch.object(auth, 'run', return_value=''), patch.object(auth, 'saved_secret', return_value='secret'), \
                patch.object(auth, 'redis_preflight'), patch.object(auth, 'redis', side_effect=redis):
            auth.invalidate()
        self.assertEqual(calls[-1], ('DEL', auth.PREFIX + 'one', auth.PREFIX + 'two'))
        self.assertFalse(any(c[0] in ('FLUSHDB', 'FLUSHALL') for c in calls))
        with patch.object(auth, 'run', return_value='id'), patch.object(auth, 'inspect', return_value=
                {'Name': '/bukae-api-server-previous-test', 'State': {'Running': True}}), patch.object(auth, 'redis') as redis:
            with self.assertRaisesRegex(auth.DeployError, 'stopped'):
                auth.invalidate()
            redis.assert_not_called()
        with patch.object(auth, 'run', return_value=''), patch.object(auth, 'saved_secret', return_value='secret'), \
                patch.object(auth, 'redis_preflight'), patch.object(auth, 'redis', return_value=['0', ['feedback:preserve']]) as redis:
            with self.assertRaises(auth.DeployError):
                auth.invalidate()
            self.assertEqual(redis.call_count, 1)

    def test_verify_checks_effective_container_env_and_health(self):
        runtime = {'State': {'Running': True, 'Health': {'Status': 'healthy'}},
                   'Config': {'Env': [k + '=' + v for k, v in auth.expected_env('saved').items()]}}
        with patch.object(auth, 'saved_secret', return_value='saved'), patch.object(auth, 'redis_preflight'), \
                patch.object(auth, 'inspect', return_value=runtime), patch.object(auth, 'probe') as probe, patch.object(auth, 'http_smoke'):
            auth.verify()
            probe.assert_called_once_with('saved')
            runtime['Config']['Env'] = ['APP_AUTH_STATE_ENABLED=false']
            with self.assertRaisesRegex(auth.DeployError, 'env mismatch'):
                auth.verify()

    def test_http_smoke_uses_only_configured_canary_and_cleans_unique_probe(self):
        values = {'APP_JWT_SECRET': 'raw-secret-' * 4, 'APP_JWT_ISSUER': 'issuer', 'APP_JWT_AUDIENCE': 'audience'}
        replies = [(200, {}, b'{"status":"UP"}'), (401, {}, b''), (401, {}, b''), (503, {'Retry-After': '1'}, b'')]
        with patch.object(auth, 'http_get', side_effect=replies) as http, patch.object(auth, 'redis', return_value='epoch') as redis, \
                patch.object(auth, 'ready_status') as ready, patch('builtins.print') as output:
            auth.http_smoke(values, 'app-secret')
            self.assertEqual(http.call_count, 4)
            self.assertEqual(ready.call_args.args[2], 'NOT_FOUND')
            self.assertEqual(redis.call_args.args[1], 'DEL')
            self.assertTrue(redis.call_args.args[2].startswith(auth.PREFIX))
            output.assert_called_once_with('AUTH_STATE_AUTHENTICATED_SMOKE=UNAVAILABLE reason=no_configured_canary')
        canary = str(auth.uuid.uuid4())
        values['APP_ACCOUNT_WITHDRAWAL_CANARY_USER_IDS'] = canary
        with patch.object(auth, 'http_get', side_effect=replies + [(200, {}, b''), (200, {}, b'')]), \
                patch.object(auth, 'redis', return_value='epoch'), patch.object(auth, 'ready_status') as ready, patch('builtins.print'):
            auth.http_smoke(values, 'app-secret')
            self.assertEqual(str(ready.call_args.args[1]), canary)
            self.assertEqual(ready.call_args.args[2], 'ACTIVE')
        with patch.object(auth, 'http_get', side_effect=replies[:3] + [(401, {}, b'')] * 3), \
                patch.object(auth, 'redis', return_value='epoch') as redis, patch.object(auth, 'ready_status'):
            with self.assertRaisesRegex(auth.DeployError, 'changing state'):
                auth.http_smoke(values, 'app-secret')
            self.assertEqual(redis.call_args.args[1], 'DEL')

    def test_signed_token_matches_base64_or_raw_secret_resolution(self):
        import base64
        import hmac
        values = {'APP_JWT_ISSUER': 'issuer', 'APP_JWT_AUDIENCE': 'audience'}
        for secret, expected in [('raw-secret-' * 4, ('raw-secret-' * 4).encode()),
                                 (base64.b64encode(b'x' * 32).decode(), b'x' * 32)]:
            values['APP_JWT_SECRET'] = secret
            token = auth.signed_token(values, 'subject')
            head, body, signature = token.split('.')
            actual = base64.urlsafe_b64decode(signature + '=')
            self.assertEqual(actual, hmac.new(expected, (head + '.' + body).encode(), hashlib.sha256).digest())
            claims = json.loads(base64.urlsafe_b64decode(body + '=' * (-len(body) % 4)))
            self.assertEqual(claims['aud'], ['audience'])
            self.assertEqual(claims['exp'] - claims['iat'], 60)

    def test_jjwt_0126_key_resolution_golden_vectors(self):
        # Captured from actual JJWT Decoders.BASE64 + the application's 32-byte fallback.
        import base64
        vectors = [
            ('x' * 43, 'xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxw='),
            ('x' * 44, 'xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx'),
            ('x' * 45, 'xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx'),
            ('AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8', 'AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8='),
            (' AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8= ', 'AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8='),
            ('a' * 76 + '\r\n' + 'a' * 4, 'a' * 80),
        ]
        for secret, expected in vectors:
            with self.subTest(length=len(secret)):
                self.assertEqual(auth.jwt_key(secret), base64.b64decode(expected))
        for secret in ['raw-secret-' * 4, 'x' * 20 + '-' + 'x' * 24, 'short', '\u0100' + 'x' * 43]:
            with self.subTest(length=len(secret)):
                self.assertEqual(auth.jwt_key(secret), secret.encode())

    def test_projection_errors_distinguish_safe_failure_categories(self):
        states = [([None, None, None], 'epoch', 'missing'),
                  (['old', 'READY', 'NOT_FOUND'], 'epoch', 'generation mismatch'),
                  (['epoch', 'CHANGING', None], 'epoch', 'phase mismatch'),
                  (['epoch', 'READY', 'ACTIVE'], 'epoch', 'status mismatch')]
        for state, epoch, category in states:
            with self.subTest(category=category), patch.object(auth, 'redis', side_effect=[state, 'run_id:' + epoch + '\r\n']):
                with self.assertRaisesRegex(auth.DeployError, category):
                    auth.ready_status('secret', 'probe-id', 'NOT_FOUND')
        with patch.object(auth, 'redis', side_effect=[['epoch', 'READY', 'NOT_FOUND'], 'run_id:epoch\r\n']):
            auth.ready_status('secret', 'probe-id', 'NOT_FOUND')

    @unittest.skipUnless(os.environ.get('BUKAE_AUTH_STATE_DOCKER_TEST') == '1', 'opt-in disposable real Redis fixture')
    def test_real_redis_acl_lua_and_prefix_only_invalidation(self):
        image = 'redis@sha256:da23c2478319ceb4903857d77a2fd7aa5137d9e9d4c8165dafbacedac6403e95'
        name = 'bukae-auth-activation-test-' + secrets.token_hex(8)
        admin, app, feedback = (secrets.token_hex(32) for _ in range(3))
        with tempfile.TemporaryDirectory() as directory:
            release = Path(directory) / ('release-' + secrets.token_hex(8))
            release.mkdir()
            acl = release / 'users.acl'
            acl.write_text('user default off\nuser bukae on #' + hashlib.sha256(admin.encode()).hexdigest() + ' ~* +@all\n')
            acl.chmod(0o444)
            try:
                auth.run('docker', 'run', '-d', '--name', name, '--label', 'com.bukae.service=redis',
                         '--memory', str(256 * 1024 * 1024), '--memory-swap', str(256 * 1024 * 1024),
                         '-p', '127.0.0.1::6379', '--mount', 'type=bind,src=' + str(acl) + ',dst=/etc/redis/users.acl,readonly',
                         image, 'redis-server', '--aclfile', '/etc/redis/users.acl', '--appendonly', 'yes',
                         '--appendfsync', 'always', '--maxmemory', '64mb', '--maxmemory-policy', 'noeviction')
                with patch.object(auth, 'REDIS', name):
                    runtime = auth.inspect(name)
                    runtime['HostConfig']['PortBindings']['6379/tcp'][0]['HostPort'] = '6379'
                    with patch.object(auth, 'BASE', Path(directory)), patch.object(auth, 'secure_path'), patch.object(auth, 'inspect', return_value=runtime):
                        self.assertEqual(auth.redis_preflight(admin), acl)
                    self.assertEqual(auth.redis(admin, 'ACL', 'SETUSER', auth.USER, *auth.app_rules(app)), 'OK')
                    existing_auth = auth.redis(admin, 'ACL', 'GETUSER', auth.USER)
                    for _ in range(2):
                        self.assertEqual(auth.redis(admin, 'ACL', 'SETUSER', auth.FEEDBACK_USER,
                                                    *auth.feedback_rules(feedback)), 'OK')
                        self.assertEqual(auth.redis(admin, 'ACL', 'GETUSER', auth.USER), existing_auth)
                        auth.probe(app)
                        auth.probe_feedback(admin, feedback)
                    queue = auth.FEEDBACK_PREFIX + 'queue'
                    record = auth.redis(feedback, 'XADD', queue, '*', 'probe', '1', user=auth.FEEDBACK_USER)
                    self.assertIn('used_memory:', auth.redis(feedback, 'INFO', 'memory', user=auth.FEEDBACK_USER))
                    self.assertEqual(auth.redis(feedback, 'XGROUP', 'CREATE', queue, 'worker', '0', user=auth.FEEDBACK_USER), 'OK')
                    auth.redis(feedback, 'XREADGROUP', 'GROUP', 'worker', 'test-consumer', 'STREAMS', queue, '>', user=auth.FEEDBACK_USER)
                    self.assertEqual(auth.redis(feedback, 'XACKDEL', queue, 'worker', 'ACKED', 'IDS', '1', record,
                                                user=auth.FEEDBACK_USER), [1])
                    self.assertEqual(auth.redis(feedback, 'XLEN', queue, user=auth.FEEDBACK_USER), 0)
                    with self.assertRaises(auth.DeployError):
                        auth.redis(feedback, 'EVAL', "return redis.call('DEL', ARGV[1])", 0,
                                   auth.PREFIX + 'delete-me', user=auth.FEEDBACK_USER)
                    auth.redis(admin, 'SET', 'feedback:preserve', 'sentinel')
                    auth.redis(admin, 'HSET', auth.PREFIX + 'delete-me', 'phase', 'CHANGING')
                    real_run = auth.run
                    def fixture_run(*args, **kwargs):
                        if args == ('docker', 'ps', '-q'):
                            return ''
                        return real_run(*args, **kwargs)
                    with patch.object(auth, 'run', side_effect=fixture_run), patch.object(auth, 'saved_secret', return_value=admin), patch.object(auth, 'redis_preflight'):
                        auth.invalidate()
                    self.assertEqual(auth.redis(admin, 'GET', 'feedback:preserve'), 'sentinel')
                    self.assertEqual(auth.redis(admin, 'EXISTS', auth.PREFIX + 'delete-me'), 0)
                    self.assertNotIn(app, real_run('docker', 'inspect', name))
            finally:
                subprocess.run(['docker', 'rm', '-f', '-v', name], capture_output=True, timeout=30)


if __name__ == '__main__':
    unittest.main()
