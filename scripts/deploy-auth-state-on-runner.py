#!/usr/bin/env python3
"""Root-only Redis feature activation helper, invoked inside the API deployment lock."""
import hashlib
import base64
import hmac
import json
import os
from pathlib import Path
import re
import secrets
import shlex
import stat
import subprocess
import sys
import time
import urllib.error
import urllib.request
import uuid

BASE = Path('/etc/bukae-redis')
API_DIR = Path('/etc/bukae-api-server')
API_ENV = Path('/tmp/bukae-api.env')
REDIS = 'bukae-redis'
API = 'bukae-api-server'
USER = 'bukae_auth'
PREFIX = 'bukae:auth:state:'
COMMANDS = ('eval', 'info', 'scan', 'hmget', 'hset', 'hdel', 'persist', 'pexpire', 'del',
            'ping', 'hello', 'auth', 'select', 'client|setinfo', 'client|setname')
FEEDBACK_USER = 'bukae_feedback'
FEEDBACK_PREFIX = 'bukae:feedback:v1:'
FEEDBACK_COMMANDS = ('hello', 'ping', 'client|setinfo', 'eval', 'info|memory', 'info|persistence', 'waitaof',
                     'hget', 'hset', 'hdel', 'hpexpire', 'zscore', 'zcard', 'zpopmin', 'zadd', 'zremrangebyscore',
                     'get', 'set', 'del', 'pexpire', 'time', 'xadd', 'xlen', 'xgroup|create',
                     'xreadgroup', 'xautoclaim', 'xpending', 'xrange', 'xackdel', 'xdel')


class DeployError(RuntimeError):
    """Only fixed diagnostics may cross the deployment logging boundary."""


def require(ok, reason):
    if not ok:
        raise DeployError(reason)


def run(*args, input=None):
    result = subprocess.run(args, input=input, text=True, capture_output=True, timeout=30)
    require(result.returncode == 0, 'command failed')
    return result.stdout.strip()


def secure_path(path, mode=None):
    for item in [*reversed(path.parents), path]:
        info = item.lstat()
        require(not stat.S_ISLNK(info.st_mode) and info.st_uid == 0, 'unsafe path ownership or link')
        require(not info.st_mode & 0o022, 'writable persistent path')
    info = path.lstat()
    if mode is not None:
        require(stat.S_ISREG(info.st_mode) and info.st_nlink == 1
                and stat.S_IMODE(info.st_mode) == mode, 'unsafe file mode or type')


def read_file(path, mode):
    secure_path(path, mode)
    fd = os.open(path, os.O_RDONLY | os.O_NOFOLLOW)
    with os.fdopen(fd) as source:
        return source.read()


def write_in_place(path, content, mode):
    secure_path(path, mode)
    # Individual bind mounts pin the inode; atomic replacement would leave Redis on the old ACL.
    fd = os.open(path, os.O_WRONLY | os.O_NOFOLLOW)
    with os.fdopen(fd, 'w') as target:
        info = os.fstat(target.fileno())
        require(info.st_uid == 0 and info.st_nlink == 1 and stat.S_ISREG(info.st_mode), 'unsafe open file')
        target.write(content)
        target.truncate()
        target.flush()
        os.fsync(target.fileno())


def api_env_path():
    # Builder owns this one deliberate link; arbitrary /tmp links are never followed.
    info = API_ENV.lstat()
    require(stat.S_ISLNK(info.st_mode) and info.st_uid == 0, 'unsafe API env link')
    target = Path(os.readlink(API_ENV))
    require(target.is_absolute() and target.parent == API_DIR
            and re.fullmatch(r'\.runtime\.env\.[A-Za-z0-9]+', target.name), 'unexpected API env target')
    secure_path(target, 0o600)
    return target


def saved_secret(name, create=False):
    path = BASE / name
    secure_path(BASE)
    if not path.exists() and not path.is_symlink() and create:
        value = secrets.token_hex(32)
        fd = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL | os.O_NOFOLLOW, 0o600)
        with os.fdopen(fd, 'w') as target:
            target.write(value + '\n')
            target.flush()
            os.fsync(target.fileno())
        directory = os.open(BASE, os.O_DIRECTORY)
        try:
            os.fsync(directory)
        finally:
            os.close(directory)
    value = read_file(path, 0o600).strip()
    require(bool(re.fullmatch('[0-9a-f]{64}', value)), 'invalid saved credential')
    return value


def inspect(name):
    value = json.loads(run('docker', 'container', 'inspect', name))
    require(len(value) == 1, 'container inspection mismatch')
    return value[0]


def redis(password, *args, user='bukae'):
    # Password and command (including ACL hashes) travel only through stdin, never process argv.
    # redis-cli special-cases INFO as unquoted text even under --json; Lua preserves a JSON bulk string.
    if args and args[0] == 'INFO':
        args = ('EVAL', "return redis.call('INFO',ARGV[1])", 0, args[1])
    command = ' '.join(json.dumps(str(arg)) for arg in args)
    output = run('docker', 'exec', '-i', REDIS, 'sh', '-c',
                 'IFS= read -r REDISCLI_AUTH; export REDISCLI_AUTH; exec redis-cli -e --no-auth-warning --json --user "$1"',
                 'sh', user, input=password + '\n' + command + '\n')
    try:
        return json.loads(output)
    except (ValueError, TypeError):
        raise DeployError('Redis command rejected') from None


def acl_records(lines):
    result = {}
    for line in lines:
        if not line.strip() or line.lstrip().startswith('#'):
            continue
        parts = shlex.split(line)
        require(len(parts) >= 3 and parts[0] == 'user' and parts[1] not in result, 'invalid ACL records')
        result[parts[1]] = parts[2:]
    return result


def validate_acl(records, admin, app, user=USER):
    require('default' in records and 'off' in records['default'] and 'on' not in records['default'], 'default ACL enabled')
    expected_admin = '#' + hashlib.sha256(admin.encode()).hexdigest()
    require('bukae' in records and expected_admin in records['bukae'] and 'on' in records['bukae']
            and '+@all' in records['bukae'] and '~*' in records['bukae'], 'admin ACL mismatch')
    if user in records:
        hashes = [part for part in records[user] if part.startswith('#')]
        require(hashes == ['#' + hashlib.sha256(app.encode()).hexdigest()], 'saved app credential mismatch')


def app_rules(password):
    return ['reset', 'on', '#' + hashlib.sha256(password.encode()).hexdigest(), '~' + PREFIX + '*', '-@all',
            *('+' + command for command in COMMANDS)]


def redis_preflight(admin):
    runtime = inspect(REDIS)
    require(runtime['State']['Running'] and runtime['Config'].get('Labels', {}).get('com.bukae.service') == 'redis', 'Redis not managed or running')
    host = runtime['HostConfig']
    require(host['Memory'] == 256 * 1024 * 1024 and host['MemorySwap'] == 256 * 1024 * 1024, 'Redis resource mismatch')
    require(host['PortBindings'] == {'6379/tcp': [{'HostIp': '127.0.0.1', 'HostPort': '6379'}]}, 'Redis exposure mismatch')
    for key, expected in [('maxmemory', str(64 * 1024 * 1024)), ('maxmemory-policy', 'noeviction'),
                          ('appendonly', 'yes'), ('appendfsync', 'always')]:
        actual = redis(admin, 'CONFIG', 'GET', key)
        require(actual == [key, expected] or actual == {key: expected}, 'Redis configuration mismatch')
    persistence = redis(admin, 'INFO', 'persistence')
    require('aof_last_write_status:ok' in persistence and 'aof_enabled:1' in persistence, 'AOF unhealthy')
    mounts = [m for m in runtime['Mounts'] if m['Destination'] == '/etc/redis/users.acl']
    require(len(mounts) == 1 and mounts[0]['Type'] == 'bind', 'ACL mount missing')
    path = Path(mounts[0]['Source'])
    require(path.parent.parent == BASE and re.fullmatch(r'release-[0-9a-f]{16}', path.parent.name)
            and path.name == 'users.acl', 'unexpected ACL mount')
    secure_path(path, 0o444)
    return path


def env_values(content):
    result = {}
    for line in content.splitlines():
        if not line.strip() or line.startswith('#'):
            continue
        require('=' in line, 'invalid runtime env')
        key, value = line.split('=', 1)
        require(key not in result, 'duplicate runtime env key')
        result[key] = value
    return result


def expected_env(password):
    return {'APP_AUTH_STATE_ENABLED': 'true', 'APP_AUTH_STATE_REDIS_HOST': '127.0.0.1',
            'APP_AUTH_STATE_REDIS_PORT': '6379', 'APP_AUTH_STATE_REDIS_USERNAME': USER,
            'APP_AUTH_STATE_REDIS_PASSWORD': password, 'APP_AUTH_STATE_REDIS_COMMAND_TIMEOUT': '500ms',
            'APP_AUTH_STATE_MAX_CONCURRENT_LOADS': '4'}


def merge_env(content, password):
    values = env_values(content)
    # Builder alone controls activation. This helper refuses to activate an unapproved render.
    require(values.get('APP_AUTH_STATE_ENABLED') == 'true', 'auth-state activation flag missing')
    wanted = expected_env(password)
    remaining = [line for line in content.splitlines() if line.split('=', 1)[0] not in wanted]
    return '\n'.join(remaining + [key + '=' + value for key, value in wanted.items()]) + '\n'


def probe(app):
    key = PREFIX + str(uuid.uuid4())
    wrong = 'bukae:auth:forbidden:' + str(uuid.uuid4())
    # One Lua invocation prevents an already-enabled API's recovery scheduler racing ACL checks.
    script = r"""
local function generation()
    return string.match(redis.call('INFO','server'),'run_id:([^\r\n]+)')
end
local function read()
    local g=generation()
    local s=redis.call('HMGET',KEYS[1],'generation','phase')
    if s[1]~=g then redis.call('DEL',KEYS[1]); return 'MISSING' end
    return s[2]
end
local function publish(nonce)
    local g=generation()
    local s=redis.call('HMGET',KEYS[1],'generation','phase','nonce')
    if s[1]~=g or s[2]~='CHANGING' or s[3]~=nonce then return 0 end
    redis.call('HSET',KEYS[1],'phase','READY','status','NOT_FOUND')
    redis.call('HDEL',KEYS[1],'revokedAt')
    redis.call('PEXPIRE',KEYS[1],30000)
    return 1
end
redis.call('HSET',KEYS[1],'generation',generation(),'phase','CHANGING','nonce','guard')
redis.call('PERSIST',KEYS[1])
assert(read()=='CHANGING')
assert(publish('wrong')==0)
assert(publish('guard')==1)
assert(read()=='READY')
redis.call('DEL',KEYS[1])
return 'OK'
"""
    try:
        require(redis(app, 'EVAL', script, 1, key, user=USER) == 'OK', 'atomic Lua ACL probe failed')
        try:
            redis(app, 'HSET', wrong, 'probe', 'denied', user=USER)
        except DeployError:
            pass
        else:
            redis(app, 'DEL', wrong, user=USER)
            raise DeployError('app ACL permits foreign prefix')
    finally:
        redis(app, 'DEL', key, user=USER)


def prepare():
    target = api_env_path()
    content = read_file(target, 0o600)
    require(env_values(content).get('APP_AUTH_STATE_ENABLED') == 'true', 'activation flag missing')
    admin = saved_secret('password')
    path = redis_preflight(admin)
    app = saved_secret('auth-password', create=True)
    disk = read_file(path, 0o444)
    validate_acl(acl_records(disk.splitlines()), admin, app)
    validate_acl(acl_records(redis(admin, 'ACL', 'LIST')), admin, app)
    rules = app_rules(app)
    lines = [line for line in disk.splitlines()
             if not (line.strip() and not line.lstrip().startswith('#')
                     and shlex.split(line)[:2] == ['user', USER])]
    lines.append('user ' + USER + ' ' + ' '.join(rules))
    write_in_place(path, '\n'.join(lines) + '\n', 0o444)
    require(redis(admin, 'ACL', 'SETUSER', USER, *rules) == 'OK', 'app ACL installation failed')
    probe(app)
    write_in_place(target, merge_env(content, app), 0o600)


def feedback_rules(password):
    return ['reset', 'on', '#' + hashlib.sha256(password.encode()).hexdigest(), '~' + FEEDBACK_PREFIX + '*', '-@all',
            *('+' + command for command in FEEDBACK_COMMANDS)]


def persist_feedback_acl(path, disk, rules):
    records = acl_records(disk.splitlines())
    if FEEDBACK_USER in records:
        require(records[FEEDBACK_USER] == rules, 'persistent feedback ACL differs')
        return
    secure_path(path, 0o444)
    # Preserve other ACL entries byte for byte and keep the inode mounted by Docker.
    record = ('' if disk.endswith('\n') else '\n') + 'user ' + FEEDBACK_USER + ' ' + ' '.join(rules) + '\n'
    fd = os.open(path, os.O_WRONLY | os.O_APPEND | os.O_NOFOLLOW)
    with os.fdopen(fd, 'ab', buffering=0) as target:
        info = os.fstat(target.fileno())
        require(info.st_uid == 0 and info.st_nlink == 1 and stat.S_ISREG(info.st_mode), 'unsafe open file')
        try:
            encoded = record.encode('ascii')
            require(target.write(encoded) == len(encoded), 'feedback ACL write incomplete')
            os.fsync(target.fileno())
        except Exception:
            target.truncate(info.st_size)
            os.fsync(target.fileno())
            raise


def feedback_env(password):
    return {'APP_FEEDBACK_ENABLED': 'true', 'APP_FEEDBACK_REDIS_HOST': '127.0.0.1',
            'APP_FEEDBACK_REDIS_PORT': '6379', 'APP_FEEDBACK_REDIS_USERNAME': FEEDBACK_USER,
            'APP_FEEDBACK_REDIS_PASSWORD': password}


def probe_feedback(admin, app):
    # Check scoped permissions without enqueueing a production feedback record or touching auth keys.
    require(redis(app, 'PING', user=FEEDBACK_USER) == 'PONG', 'feedback ACL authentication failed')
    require(redis(admin, 'ACL', 'DRYRUN', FEEDBACK_USER, 'XADD', FEEDBACK_PREFIX + 'queue', '*', 'probe', '1') == 'OK',
            'feedback stream ACL probe failed')
    require(redis(admin, 'ACL', 'DRYRUN', FEEDBACK_USER, 'DEL', PREFIX + 'probe') != 'OK', 'feedback ACL permits auth keys')
    require(redis(admin, 'ACL', 'DRYRUN', FEEDBACK_USER, 'FLUSHDB') != 'OK', 'feedback ACL permits database flush')


def feedback_prepare():
    target = api_env_path()
    content = read_file(target, 0o600)
    values = env_values(content)
    require(values.get('APP_FEEDBACK_ENABLED') == 'true', 'feedback activation flag missing')
    require(values.get('APP_AUTH_STATE_ENABLED') == 'true', 'feedback requires Redis auth state')
    admin = saved_secret('password')
    path = redis_preflight(admin)
    app = saved_secret('feedback-password', create=True)
    disk = read_file(path, 0o444)
    validate_acl(acl_records(disk.splitlines()), admin, app, FEEDBACK_USER)
    validate_acl(acl_records(redis(admin, 'ACL', 'LIST')), admin, app, FEEDBACK_USER)
    rules = feedback_rules(app)
    persist_feedback_acl(path, disk, rules)
    require(redis(admin, 'ACL', 'SETUSER', FEEDBACK_USER, *rules) == 'OK', 'feedback ACL installation failed')
    probe_feedback(admin, app)
    wanted = feedback_env(app)
    remaining = [line for line in content.splitlines() if line.split('=', 1)[0] not in wanted]
    write_in_place(target, '\n'.join(remaining + [key + '=' + value for key, value in wanted.items()]) + '\n', 0o600)


def feedback_verify():
    app = saved_secret('feedback-password')
    admin = saved_secret('password')
    redis_preflight(admin)
    runtime = inspect(API)
    require(runtime['State']['Running'] and runtime['State'].get('Health', {}).get('Status') == 'healthy', 'API unhealthy')
    actual = env_values('\n'.join(runtime['Config']['Env']))
    require(actual.get('APP_AUTH_STATE_ENABLED') == 'true', 'runtime feedback requires Redis auth state')
    require(all(actual.get(key) == value for key, value in feedback_env(app).items()), 'runtime feedback env mismatch')
    probe_feedback(admin, app)


def invalidate():
    # Inspect all API images, including the renamed rollback container, before deleting projections.
    for identifier in run('docker', 'ps', '-q').splitlines():
        item = inspect(identifier)
        require(not (item['Name'].lstrip('/').startswith(API) and item['State']['Running']), 'API must be stopped')
    admin = saved_secret('password')
    redis_preflight(admin)
    cursor = '0'
    while True:
        cursor, keys = redis(admin, 'SCAN', cursor, 'MATCH', PREFIX + '*', 'COUNT', '100')
        require(all(key.startswith(PREFIX) for key in keys), 'unexpected invalidation key')
        for offset in range(0, len(keys), 100):
            redis(admin, 'DEL', *keys[offset:offset + 100])
        if str(cursor) == '0':
            break


def jwt_key(secret):
    """Match JJWT 0.12.6 Base64.decodeFast, including unpadded input and edge trimming."""
    raw = secret.encode()
    alphabet = {char: index for index, char in enumerate('ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/')}
    alphabet['='] = 0
    try:
        if not secret:
            return raw
        start, end = 0, len(secret) - 1
        # JJWT trims invalid Latin-1 edge characters, but rejects invalid interior characters.
        while start < end and ord(secret[start]) <= 255 and secret[start] not in alphabet:
            start += 1
        while end > 0 and ord(secret[end]) <= 255 and secret[end] not in alphabet:
            end -= 1
        if ord(secret[start]) > 255 or ord(secret[end]) > 255:
            return raw
        padding = (2 if end > 0 and secret[end - 1] == '=' else 1) if secret[end] == '=' else 0
        count = end - start + 1
        separators = (count // 78) * 2 if len(secret) > 76 and secret[76] == '\r' else 0
        length = ((count - separators) * 6 >> 3) - padding
        if length < 0:
            return raw
        decoded = bytearray()
        groups = 0
        while len(decoded) < (length // 3) * 3:
            value = 0
            for _ in range(4):
                value = (value << 6) | alphabet[secret[start]]
                start += 1
            decoded.extend(value.to_bytes(3, 'big'))
            groups += 1
            if separators and groups == 19:
                start += 2
                groups = 0
        if len(decoded) < length:
            value, shift = 0, 18
            while start <= end - padding:
                value |= alphabet[secret[start]] << shift
                start += 1
                shift -= 6
            for shift in range(16, -1, -8):
                if len(decoded) < length:
                    decoded.append((value >> shift) & 255)
        return bytes(decoded) if len(decoded) >= 32 else raw
    except (KeyError, IndexError, ValueError, OverflowError):
        return raw


def signed_token(values, subject):
    key = jwt_key(values.get('APP_JWT_SECRET', ''))
    require(len(key) >= 32, 'JWT signing configuration invalid')
    require(values.get('APP_JWT_ISSUER') and values.get('APP_JWT_AUDIENCE'), 'JWT claims configuration missing')
    now = int(time.time())
    def encoded(value):
        return base64.urlsafe_b64encode(json.dumps(value, separators=(',', ':')).encode()).rstrip(b'=').decode()
    head = encoded({'alg': 'HS256', 'typ': 'JWT'})
    body = encoded({'sub': str(subject), 'iss': values['APP_JWT_ISSUER'], 'aud': [values['APP_JWT_AUDIENCE']],
                    'iat': now, 'nbf': now, 'exp': now + 60, 'roles': ['USER']})
    unsigned = head + '.' + body
    signature = base64.urlsafe_b64encode(hmac.new(key, unsigned.encode(), hashlib.sha256).digest()).rstrip(b'=').decode()
    return unsigned + '.' + signature


def http_get(path, token=None):
    headers = {'Authorization': 'Bearer ' + token} if token else {}
    request = urllib.request.Request('http://127.0.0.1:8080' + path, headers=headers, method='GET')
    try:
        # Ignore proxy environment and never follow redirects away from the fixed loopback origin.
        class NoRedirect(urllib.request.HTTPRedirectHandler):
            def redirect_request(self, request, response, code, message, headers, newurl):
                return None
        opener = urllib.request.build_opener(urllib.request.ProxyHandler({}), NoRedirect())
        with opener.open(request, timeout=5) as response:
            return response.status, response.headers, response.read(1048576)
    except urllib.error.HTTPError as error:
        return error.code, error.headers, error.read(1048576)
    except (OSError, urllib.error.URLError):
        raise DeployError('local API unavailable') from None


def ready_status(app, subject, expected):
    state = redis(app, 'HMGET', PREFIX + str(subject), 'generation', 'phase', 'status', user=USER)
    info = redis(app, 'INFO', 'server', user=USER)
    generation = next((line.split(':', 1)[1] for line in info.splitlines() if line.startswith('run_id:')), None)
    # Fixed categories only: never include subject, state contents, generation or credentials.
    require(isinstance(state, list) and len(state) == 3, 'HTTP auth-state projection malformed')
    require(state != [None, None, None], 'HTTP auth-state projection missing')
    require(generation is not None and state[0] == generation, 'HTTP auth-state projection generation mismatch')
    require(state[1] == 'READY', 'HTTP auth-state projection phase mismatch')
    require(state[2] == expected, 'HTTP auth-state projection status mismatch')


def http_smoke(values, app):
    status, _, body = http_get('/actuator/health/liveness')
    require(status == 200 and json.loads(body).get('status') == 'UP', 'local API liveness failed')
    require(http_get('/api/v1/users/me', 'invalid.jwt.value')[0] == 401, 'invalid JWT accepted')
    subject = uuid.uuid4()
    key = PREFIX + str(subject)
    try:
        token = signed_token(values, subject)
        require(http_get('/api/v1/users/me', token)[0] == 401, 'unknown identity not denied')
        ready_status(app, subject, 'NOT_FOUND')
        begin = "local g=string.match(redis.call('INFO','server'),'run_id:([^\\r\\n]+)'); redis.call('HSET',KEYS[1],'generation',g,'phase','CHANGING','nonce',ARGV[1]); redis.call('HDEL',KEYS[1],'status','revokedAt'); redis.call('PERSIST',KEYS[1]); return g"
        for attempt in range(3):
            require(redis(app, 'EVAL', begin, 1, key, str(uuid.uuid4()), user=USER), 'changing HTTP probe failed')
            status, headers, _ = http_get('/api/v1/users/me', token)
            if status == 503:
                require(headers.get('Retry-After') == '1', 'changing state retry header failed')
                break
            # Scheduled recovery may restore NOT_FOUND between the probe write and request.
            require(status == 401 and attempt < 2, 'changing state HTTP contract failed')
            ready_status(app, subject, 'NOT_FOUND')
    finally:
        redis(app, 'DEL', key, user=USER)
    configured = [value.strip() for value in values.get('APP_ACCOUNT_WITHDRAWAL_CANARY_USER_IDS', '').split(',') if value.strip()]
    if not configured:
        print('AUTH_STATE_AUTHENTICATED_SMOKE=UNAVAILABLE reason=no_configured_canary')
        return
    try:
        canary = uuid.UUID(configured[0])
    except ValueError:
        raise DeployError('invalid configured canary') from None
    token = signed_token(values, canary)
    for _ in range(2):
        require(http_get('/api/v1/users/me', token)[0] == 200, 'configured canary authentication failed')
    ready_status(app, canary, 'ACTIVE')
    print('AUTH_STATE_AUTHENTICATED_SMOKE=PASS')


def verify():
    app = saved_secret('auth-password')
    admin = saved_secret('password')
    redis_preflight(admin)
    runtime = inspect(API)
    require(runtime['State']['Running'] and runtime['State'].get('Health', {}).get('Status') == 'healthy', 'API unhealthy')
    actual = env_values('\n'.join(runtime['Config']['Env']))
    require(all(actual.get(key) == value for key, value in expected_env(app).items()), 'runtime auth-state env mismatch')
    probe(app)
    http_smoke(actual, app)


def main():
    require(os.geteuid() == 0 and len(sys.argv) == 2 and sys.argv[1] in
            ('prepare', 'invalidate', 'verify', 'feedback_prepare', 'feedback_verify'), 'root and fixed mode required')
    os.umask(0o077)
    mode = sys.argv[1]
    globals()[mode]()
    marker = mode if mode.startswith('feedback_') else 'auth_state_' + mode
    print(marker.upper() + '=PASS')


if __name__ == '__main__':
    service = 'FEEDBACK' if len(sys.argv) == 2 and sys.argv[1] in ('feedback_prepare', 'feedback_verify') else 'AUTH_STATE'
    try:
        main()
    except DeployError as error:
        print(service + '=FAIL reason=' + str(error), file=sys.stderr)
        sys.exit(1)
    except Exception:
        print(service + '=FAIL reason=host operation failed', file=sys.stderr)
        sys.exit(1)
