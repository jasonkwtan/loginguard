local key = KEYS[1]
local account = ARGV[1]
local attempts = tonumber(ARGV[2])
local window = tonumber(ARGV[3])
local max_keys = tonumber(ARGV[4])

-- Use Redis time so both replicas agree on the same window boundary.
local time = redis.call('TIME')
local now = tonumber(time[1]) * 1000 + math.floor(tonumber(time[2]) / 1000)
local remaining = window - (now % window)
local count = redis.call('HGET', key, account)

if count then
    if tonumber(count) >= attempts then
        return remaining
    end
    redis.call('HINCRBY', key, account, 1)
else
    local size = redis.call('HLEN', key)
    if size >= max_keys then
        return remaining
    end
    redis.call('HSET', key, account, 1)
    if size == 0 then
        redis.call('PEXPIRE', key, remaining)
    end
end

return 0
