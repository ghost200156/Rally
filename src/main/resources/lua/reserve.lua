-- KEYS: seat snapshot, outstanding users, FIFO, dispatch schedule
-- ARGV: lesson, user, request id, now
local pending = redis.call('HGET', KEYS[2], ARGV[2])
if pending then return pending end
local start = redis.call('HGET', KEYS[1], 'start')
if not start then return 'COLD' end
if tonumber(start) <= tonumber(ARGV[4]) then return 'CLOSED' end
if redis.call('HEXISTS', KEYS[1], ARGV[2]) == 1 then return 'ACTIVE' end

-- Single Redis instance. Each day starts at midnight UTC+8.
-- Half-open minute ranges allow back-to-back lessons.
local duration = tonumber(redis.call('HGET', KEYS[1], 'minutes'))
if not duration then
    redis.call('DEL', KEYS[1])
    return 'COLD'
end
local first = math.floor(tonumber(start) / 60000) + 480
local last = first + duration
local prefix = 'rally:calendar:' .. ARGV[2] .. ':'
for minute=first,last-1 do
    local key = prefix .. math.floor(minute / 1440)
    if redis.call('GETBIT', key, minute % 1440) == 1 then return 'OVERLAP' end
end
for day=math.floor(first/1440),math.floor((last-1)/1440) do
    local key = prefix .. day
    for minute=math.max(first,day*1440),math.min(last,(day+1)*1440)-1 do
        redis.call('SETBIT', key, minute % 1440, 1)
    end
    redis.call('EXPIREAT', key, ((day+1)*1440-480)*60)
end
-- Keep the original range so cancellation never depends on a stock snapshot.
local owner = prefix .. 'lesson:' .. ARGV[1]
redis.call('SET', owner, ARGV[3] .. ':' .. first .. ':' .. last)
redis.call('EXPIREAT', owner, (math.floor((last-1)/1440)*1440+1440-480)*60)

local ticket = 'WAITING:' .. ARGV[3]
if tonumber(redis.call('HGET', KEYS[1], 'stock')) > 0 then
    redis.call('HINCRBY', KEYS[1], 'stock', -1)
    ticket = 'RESERVED:' .. ARGV[3]
end
redis.call('HSET', KEYS[2], ARGV[2], ticket)
redis.call('RPUSH', KEYS[3], ARGV[2] .. ':' .. ticket)
redis.call('ZADD', KEYS[4], 'NX', ARGV[4], ARGV[1])
return ticket
