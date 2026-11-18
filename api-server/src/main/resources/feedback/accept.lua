local pending = redis.call('HGET', KEYS[2], ARGV[1])
local completed = redis.call('HGET', KEYS[3], ARGV[1])
local receipt = pending or completed
if receipt and receipt ~= ARGV[2] then return -1 end

local persistence = redis.call('INFO', 'persistence')
if not string.find(persistence, 'aof_enabled:1', 1, true)
    or not string.find(persistence, 'aof_last_write_status:ok', 1, true) then
    return 0
end
local memory = redis.call('INFO', 'memory')
local used = tonumber(string.match(memory, 'used_memory:(%d+)'))
local policy = string.match(memory, 'maxmemory_policy:([^\r\n]+)')
if not used or policy ~= 'noeviction' then return 0 end
if not receipt then
    -- Leave headroom for auth and never trim or expire accepted, unacknowledged work.
    if used >= tonumber(ARGV[4]) or redis.call('XLEN', KEYS[1]) >= tonumber(ARGV[5]) then
        return 0
    end
    redis.call('HSET', KEYS[2], ARGV[1], ARGV[2])
    local added = redis.pcall('XADD', KEYS[1], '*', 'receipt', ARGV[1], 'payload', ARGV[3], 'owner', ARGV[6])
    if added.err then
        redis.call('HDEL', KEYS[2], ARGV[1])
        return redis.error_reply('Unable to append feedback')
    end
end

-- An exact retry also needs its own write offset. WAITAOF on a fresh connection
-- without a write could otherwise report an unrelated or empty offset.
redis.call('SET', KEYS[4], '1')
return 1
