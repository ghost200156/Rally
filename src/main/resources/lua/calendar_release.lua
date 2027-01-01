-- ARGV: user, lesson, request id (empty when cancelling under the lesson lock)
local prefix = 'rally:calendar:' .. ARGV[1] .. ':'
local owner = prefix .. 'lesson:' .. ARGV[2]
local range = redis.call('GET', owner)
if not range then return 0 end
local request, first, last = string.match(range, '^([^:]+):(%d+):(%d+)$')
if ARGV[3] ~= '' and request ~= ARGV[3] then return 0 end
first, last = tonumber(first), tonumber(last)
for day=math.floor(first/1440),math.floor((last-1)/1440) do
    local key = prefix .. day
    if redis.call('EXISTS', key) == 1 then
        for minute=math.max(first,day*1440),math.min(last,(day+1)*1440)-1 do
            redis.call('SETBIT', key, minute % 1440, 0)
        end
    end
end
redis.call('DEL', owner)
return 1
