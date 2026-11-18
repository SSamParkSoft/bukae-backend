#!lua flags=allow-oom
local id = ARGV[3]
if redis.call('GET', KEYS[6]) ~= ARGV[1] then return 0 end
if #redis.call('XPENDING', KEYS[1], ARGV[2], id, id, 1) == 0 then return 0 end
local entry = redis.call('XRANGE', KEYS[1], id, id)
if #entry == 0 then return 0 end

local reason = ARGV[4]
if reason ~= '' then
    local persistence = redis.call('INFO', 'persistence')
    if not string.find(persistence, 'aof_enabled:1', 1, true)
        or not string.find(persistence, 'aof_last_write_status:ok', 1, true) then
        return 0
    end
    if redis.call('XLEN', KEYS[5]) >= tonumber(ARGV[5]) then return -1 end
end
local fields = entry[1][2]
local receipt
for i = 1, #fields, 2 do
    if fields[i] == 'receipt' then receipt = fields[i + 1] end
end
local digest = receipt and redis.call('HGET', KEYS[2], receipt)
if digest then
    -- Bound completed receipts independently of pending ones. Both the digest
    -- and its age index must age out, including when the queue remains idle.
    local now = redis.call('TIME')
    local nowMillis = tonumber(now[1]) * 1000 + math.floor(tonumber(now[2]) / 1000)
    redis.call('ZREMRANGEBYSCORE', KEYS[4], '-inf', nowMillis - tonumber(ARGV[7]))
    if not redis.call('ZSCORE', KEYS[4], receipt)
        and redis.call('ZCARD', KEYS[4]) >= tonumber(ARGV[6]) then
        local oldest = redis.call('ZPOPMIN', KEYS[4])[1]
        redis.call('HDEL', KEYS[3], oldest)
    end
    redis.call('HSET', KEYS[3], receipt, digest)
    redis.call('HPEXPIRE', KEYS[3], ARGV[7], 'FIELDS', 1, receipt)
    redis.call('ZADD', KEYS[4], nowMillis, receipt)
    redis.call('PEXPIRE', KEYS[4], ARGV[7])
end

-- Store the original fields before acknowledging poison. All writes are in
-- one AOF transaction. A quarantine-capacity failure leaves the source pending.
if reason ~= '' then
    redis.call('XADD', KEYS[5], '*', 'streamId', id, 'reason', reason, unpack(fields))
end
local deleted = redis.call('XACKDEL', KEYS[1], ARGV[2], 'ACKED', 'IDS', 1, id)
if deleted[1] ~= 1 then return redis.error_reply('Feedback entry remained referenced') end
if digest then redis.call('HDEL', KEYS[2], receipt) end
return 1
