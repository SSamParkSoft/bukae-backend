-- INFO and state access share one atomic command, so a cached client epoch is never trusted.
local generation = string.match(redis.call('INFO', 'server'), 'run_id:([^\r\n]+)')
if not generation then return redis.error_reply('Missing Redis generation') end
local state = redis.call('HMGET', KEYS[1], 'generation', 'phase', 'status', 'revokedAt')
if state[1] ~= generation then
    -- Old pending records have no TTL; cursor reads reclaim them after a Redis restart.
    redis.call('DEL', KEYS[1])
    return {'MISSING', '', ''}
end
if state[2] == 'CHANGING' then return {'CHANGING', '', ''} end
if state[2] ~= 'READY' then return redis.error_reply('Invalid auth state') end
return {'READY', state[3] or '', state[4] or ''}
