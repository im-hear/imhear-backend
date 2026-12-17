local now = tonumber(redis.call('TIME')[1])
if redis.call('EXISTS', KEYS[1]) == 0 then return 'INVALID:0:0:0' end
if redis.call('HGET', KEYS[1], 'member') ~= ARGV[1]
    or redis.call('HGET', KEYS[1], 'revoked') ~= '0'
    or not redis.call('ZSCORE', KEYS[2], ARGV[2]) then return 'INVALID:0:0:0' end
local idle = tonumber(redis.call('HGET', KEYS[1], 'idle'))
local absolute = tonumber(redis.call('HGET', KEYS[1], 'absolute'))
if not idle or not absolute or idle <= now or absolute <= now then return 'INVALID:0:0:0' end
return 'OK:' .. now .. ':' .. idle .. ':' .. absolute
