-- Install under the MySQL lesson lock. Outstanding users get first claim on free seats.
if redis.call('EXISTS', KEYS[1]) == 1 then return 0 end
local stock = math.max(0, tonumber(ARGV[2]) - redis.call('HLEN', KEYS[2]))
redis.call('HSET', KEYS[1], 'start', ARGV[1], 'stock', stock)
redis.call('HSET', KEYS[1], 'minutes', ARGV[3])
for i=4,#ARGV do redis.call('HSET', KEYS[1], ARGV[i], '1') end
redis.call('EXPIRE', KEYS[1], 300)
return 1
