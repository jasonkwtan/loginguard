local state, expiry = KEYS[1], KEYS[2]
local account = ARGV[1]
local attempts, window, max_keys = tonumber(ARGV[2]), tonumber(ARGV[3]), tonumber(ARGV[4])
local capacity = attempts * window

local time = redis.call('TIME')
local now = tonumber(time[1]) * 1000 + math.floor(tonumber(time[2]) / 1000)
local stored = redis.call('HGET', state, account)
local credits, charged_at = capacity, now

if stored then
    local balance, timestamp = stored:match('^(%d+):(%d+)$')
    credits, charged_at = tonumber(balance), tonumber(timestamp)
    local elapsed = math.min(window, math.max(0, now - charged_at))
    charged_at = math.max(now, charged_at)
    credits = credits + math.min(capacity - credits, elapsed * attempts)
    if credits < window then
        return charged_at - now + math.ceil((window - credits) / attempts)
    end
elseif redis.call('HLEN', state) >= max_keys then
    -- Reclaim one fully refilled bucket only when a new email needs its slot.
    local oldest = redis.call('ZRANGE', expiry, 0, 0, 'WITHSCORES')
    if not oldest[1] then
        return redis.error_reply('Missing login token bucket expiry index')
    end
    local wait = tonumber(oldest[2]) - now
    if wait > 0 then
        return wait
    end
    redis.call('HDEL', state, oldest[1])
    redis.call('ZREM', expiry, oldest[1])
end

-- A token costs window credits, and each millisecond restores attempts credits.
credits = credits - window
local full_at = charged_at + math.ceil((capacity - credits) / attempts)
redis.call('HSET', state, account, string.format('%.0f:%.0f', credits, charged_at))
redis.call('ZADD', expiry, full_at, account)
local idle_until = charged_at + window
redis.call('PEXPIREAT', state, idle_until)
redis.call('PEXPIREAT', expiry, idle_until)
return 0
