local generation = string.match(redis.call('INFO', 'server'), 'run_id:([^\r\n]+)')
if not generation then return redis.error_reply('Missing Redis generation') end
-- Do not expire pending records: recovery must read fresh database authority under its fence.
redis.call('HSET', KEYS[1], 'generation', generation, 'phase', 'CHANGING', 'nonce', ARGV[1])
redis.call('HDEL', KEYS[1], 'status', 'revokedAt')
redis.call('PERSIST', KEYS[1])
return generation
