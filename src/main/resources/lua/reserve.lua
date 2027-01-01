-- KEYS: seat snapshot, outstanding users, FIFO, dispatch schedule
-- ARGV: lesson, user, request id, now
local pending = redis.call('HGET', KEYS[2], ARGV[2])
if pending then return pending end
local start = redis.call('HGET', KEYS[1], 'start')
if not start then return 'COLD' end
if tonumber(start) <= tonumber(ARGV[4]) then return 'CLOSED' end
if redis.call('HEXISTS', KEYS[1], ARGV[2]) == 1 then return 'ACTIVE' end

local ticket = 'WAITING:' .. ARGV[3]
if tonumber(redis.call('HGET', KEYS[1], 'stock')) > 0 then
    redis.call('HINCRBY', KEYS[1], 'stock', -1)
    ticket = 'RESERVED:' .. ARGV[3]
end
redis.call('HSET', KEYS[2], ARGV[2], ticket)
redis.call('RPUSH', KEYS[3], ARGV[2] .. ':' .. ticket)
redis.call('ZADD', KEYS[4], 'NX', ARGV[4], ARGV[1])
return ticket
