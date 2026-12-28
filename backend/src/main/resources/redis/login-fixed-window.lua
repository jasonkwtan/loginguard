local key = KEYS[1]
local account = ARGV[1]
local attempts = tonumber(ARGV[2])
local window = tonumber(ARGV[3])
local max_keys = tonumber(ARGV[4])

local count = redis.call('HGET', key, account)
local size = not count and redis.call('HLEN', key)
if (count and tonumber(count) >= attempts) or (size and size >= max_keys) then
    -- A clock rollback can leave the original expiry beyond the next boundary.
    -- Zero means admission to Java, so round a live sub-millisecond TTL up.
    local ttl = redis.call('PTTL', key)
    return ttl == 0 and 1 or ttl
end

redis.call('HINCRBY', key, account, 1)
if size == 0 then
    local time = redis.call('TIME')
    local now = tonumber(time[1]) * 1000 + math.floor(tonumber(time[2]) / 1000)
    redis.call('PEXPIRE', key, window - (now % window))
end
return 0
