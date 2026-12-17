local now = tonumber(redis.call('TIME')[1])
if redis.call('EXISTS', KEYS[1]) == 0 then return 'INVALID:0:0:0' end
if redis.call('HGET', KEYS[1], 'member') ~= ARGV[1] then return 'INVALID:0:0:0' end
if redis.call('HGET', KEYS[1], 'revoked') ~= '0' then return 'INVALID:0:0:0' end
local absolute = tonumber(redis.call('HGET', KEYS[1], 'absolute'))
local idle = tonumber(redis.call('HGET', KEYS[1], 'idle'))
if not absolute or not idle or absolute <= now or idle <= now
    or not redis.call('ZSCORE', KEYS[2], ARGV[5]) then return 'INVALID:0:0:0' end
if redis.call('HEXISTS', KEYS[1], 'used:' .. ARGV[2]) == 1 then
    redis.call('HSET', KEYS[1], 'revoked', '1')
    redis.call('ZREM', KEYS[2], ARGV[5])
    return 'REUSED:0:0:0'
end
if redis.call('HGET', KEYS[1], 'current') ~= ARGV[2] then return 'INVALID:0:0:0' end
idle = math.min(now + tonumber(ARGV[4]), absolute)
redis.call('HSET', KEYS[1], 'used:' .. ARGV[2], '1', 'current', ARGV[3], 'idle', idle)
redis.call('ZADD', KEYS[2], idle, ARGV[5])
return 'OK:' .. now .. ':' .. idle .. ':' .. absolute
