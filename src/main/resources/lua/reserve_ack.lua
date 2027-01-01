-- Only acknowledge the committed prefix. Late acknowledgements cannot remove new requests.
for i=3,#ARGV do
    if redis.call('LINDEX', KEYS[3], 0) ~= ARGV[i] then return 0 end
    redis.call('LPOP', KEYS[3])
    redis.call('HDEL', KEYS[2], string.match(ARGV[i], '^%d+'))
end
redis.call('DEL', KEYS[1])
if redis.call('LLEN', KEYS[3]) == 0 then
    redis.call('ZREM', KEYS[4], ARGV[1])
else
    redis.call('ZADD', KEYS[4], ARGV[2], ARGV[1])
end
return 1
