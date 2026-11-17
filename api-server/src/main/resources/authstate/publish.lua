local generation = string.match(redis.call('INFO', 'server'), 'run_id:([^\r\n]+)')
if not generation then return redis.error_reply('Missing Redis generation') end
local state = redis.call('HMGET', KEYS[1], 'generation', 'phase', 'nonce')
-- Never create a missing key. Superseded guards and AOF records from old boots cannot publish.
if generation ~= ARGV[1] or state[1] ~= generation or state[2] ~= 'CHANGING' or state[3] ~= ARGV[2] then
    return 0
end
redis.call('HSET', KEYS[1], 'phase', 'READY', 'status', ARGV[3], 'revokedAt', ARGV[4])
redis.call('PEXPIRE', KEYS[1], ARGV[5])
return 1
