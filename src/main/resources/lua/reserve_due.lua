local due = redis.call('ZRANGEBYSCORE', KEYS[1], '-inf', ARGV[1], 'LIMIT', 0, 32)
for _,lesson in ipairs(due) do redis.call('ZADD', KEYS[1], ARGV[2], lesson) end
return due
