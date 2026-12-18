local now = tonumber(redis.call('TIME')[1])
local idle = now + tonumber(ARGV[3])
local absolute = now + tonumber(ARGV[4])
redis.call('ZREMRANGEBYSCORE', KEYS[2], '-inf', now)
if redis.call('ZCARD', KEYS[2]) >= tonumber(ARGV[5]) then return 'LIMIT:0:0:0' end
if redis.call('EXISTS', KEYS[1]) == 1 then return 'COLLISION:0:0:0' end
redis.call('HSET', KEYS[1], 'member', ARGV[1], 'current', ARGV[2],
    'idle', idle, 'absolute', absolute, 'revoked', '0')
redis.call('EXPIREAT', KEYS[1], absolute)
redis.call('ZADD', KEYS[2], idle, ARGV[6])
if redis.call('TTL', KEYS[2]) < tonumber(ARGV[4]) then redis.call('EXPIRE', KEYS[2], ARGV[4]) end
return 'OK:' .. now .. ':' .. idle .. ':' .. absolute
