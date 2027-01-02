-- A delayed duplicate must not remove a later order for the same user.
if redis.call('HGET', KEYS[2], ARGV[1]) == ARGV[2] then
    redis.call('HDEL', KEYS[2], ARGV[1])
    redis.call('DEL', KEYS[1])
end
return redis.call('HDEL', KEYS[3], ARGV[2])
