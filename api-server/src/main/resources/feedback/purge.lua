#!lua flags=allow-oom
if redis.call('GET', KEYS[2]) ~= ARGV[1] then return -1 end
return redis.call('XDEL', KEYS[1], unpack(ARGV, 2))
