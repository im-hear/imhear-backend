if redis.call('EXISTS', KEYS[1]) == 0 then return 'OK' end
if redis.call('HGET', KEYS[1], 'current') == ARGV[1]
    or redis.call('HEXISTS', KEYS[1], 'used:' .. ARGV[1]) == 1 then
    redis.call('HSET', KEYS[1], 'revoked', '1')
    redis.call('ZREM', KEYS[2], ARGV[2])
end
return 'OK'
