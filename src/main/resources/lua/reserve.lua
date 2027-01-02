-- Inventory, pending users and a recovery copy of each order. Single Redis instance.
local existing = redis.call('HGET', KEYS[2], ARGV[1])
if existing then return existing end
local start = redis.call('HGET', KEYS[1], 'start')
if not start then return 'COLD' end
if tonumber(start) <= tonumber(ARGV[3]) then return 'CLOSED' end
if redis.call('HEXISTS', KEYS[1], ARGV[1]) == 1 then return 'ACTIVE' end
if tonumber(redis.call('HGET', KEYS[1], 'stock')) <= 0 then return 'FULL' end
redis.call('HINCRBY', KEYS[1], 'stock', -1)
redis.call('HSET', KEYS[2], ARGV[1], ARGV[2])
redis.call('HSET', KEYS[3], ARGV[2], ARGV[4])
return 'NEW'
